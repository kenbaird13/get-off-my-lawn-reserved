package draylar.goml;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.TagParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Drives an unmodified production Fabric server through its console. Never loaded as a mod. */
public final class DedicatedServerTest {
    private static final List<String> PLAYER_COMMANDS = List.of(
            "help", "list", "escape", "trust TestPlayer", "untrust TestPlayer", "addowner TestPlayer",
            "admin adminmode", "admin general", "admin world", "admin info", "admin remove",
            "admin fixaugments", "admin removeowner TestPlayer", "admin list TestPlayer");

    public static void main(String[] command) throws Exception {
        Path world = Files.createTempDirectory(Path.of("."), "world-");
        Files.writeString(Path.of("eula.txt"), "eula=true\n");
        Files.writeString(Path.of("server.properties"), """
                server-ip=127.0.0.1
                server-port=0
                white-list=true
                level-type=minecraft:flat
                generator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:stone","height":4}]}
                generate-structures=false
                view-distance=2
                simulation-distance=2
                level-name=%s
                """.formatted(world.getFileName()));

        Path save = world.resolve("dimensions/minecraft/overworld/data/cardinal-components/world.dat");
        Files.createDirectories(save.getParent());
        CompoundTag fixture = fixture();
        NbtIo.writeCompressed(fixture, save);

        boot(command);
        long remaining = checkSave(save, fixture, 36_001);
        boot(command);
        checkSave(save, fixture, remaining);
        System.out.println("Dedicated server restart, console commands and claim persistence passed.");
    }

    private static void boot(String[] command) throws Exception {
        Process server = new ProcessBuilder(command).redirectErrorStream(true).start();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                var console = executor.submit(() -> {
                    exerciseConsole(server);
                    return null;
                });
                console.get(3, TimeUnit.MINUTES);
                if (!server.waitFor(15, TimeUnit.SECONDS) || server.exitValue() != 0) {
                    throw new AssertionError("Dedicated server did not exit cleanly");
                }
            } finally {
                if (server.isAlive()) server.destroyForcibly();
            }
        }
    }

    private static void exerciseConsole(Process server) throws IOException {
        try (var log = server.inputReader(); var input = server.outputWriter()) {
            await(log, "Done (");
            for (String subcommand : PLAYER_COMMANDS) {
                System.out.println("> goml " + subcommand);
                input.write("goml " + subcommand + "\n");
                input.flush();
                String response = await(log, "System chat:");
                if (!response.endsWith("A player is required to run this command here")) {
                    throw new AssertionError("Unexpected console response to goml " + subcommand + ": " + response);
                }
            }
            input.write("goml admin reload\ngoml admin updateallclaims\nsave-all flush\n");
            input.flush();
            await(log, "Reloaded config");
            await(log, "Updated all claims");
            await(log, "Saved the game");
            input.write("stop\n");
            input.flush();
            await(log, "Stopping server");
            while (readLine(log) != null) {
                // Check shutdown for save errors too.
            }
        }
    }

    private static String await(BufferedReader log, String expected) throws IOException {
        String line;
        while ((line = readLine(log)) != null) {
            if (line.contains(expected)) return line;
        }
        throw new AssertionError("Server exited before reporting " + expected);
    }

    private static String readLine(BufferedReader log) throws IOException {
        String line = log.readLine();
        if (line != null) {
            if (!line.contains("Force-loading class")) System.out.println(line);
            if (line.contains("/ERROR]") || line.contains("/FATAL]") || line.contains("Exception in thread")
                    || line.contains("Unexpected exception") || line.contains("Unknown or incomplete command")) {
                throw new AssertionError(line);
            }
        }
        return line;
    }

    // Keep both positions far from spawn. The first tick must take one payment in an unloaded chunk.
    private static CompoundTag fixture() throws Exception {
        var anchor = new BlockPos(1_000_000, 64, 1000);
        var root = TagParser.parseCompoundFully("""
                {data:{cardinal_components:{"goml:claims":{
                  Version:1,
                  Claims:[{
                    Type:"goml:makeshift_claim_anchor",Pos:%dL,
                    Box:{OriginPos:%dL,Radius:10,Height:10,NoShift:0b},
                    Owners:[[I;1,2,3,4]],Trusted:[[I;5,6,7,8]],
                    Augments:[{Type:"goml:radar",Pos:{X:1000001,Y:64,Z:1000}}],
                    Maintenance:{Version:1,Initialized:1b,RemainingTicks:1L,Overdue:0b,
                      Items:[{Slot:3,Stack:{id:"minecraft:diamond",count:8}}]}
                  }],
                  PendingMaintenanceDrops:[{Pos:%dL,Items:[{id:"minecraft:emerald",count:4}]}]
                }}}}
                """.formatted(anchor.asLong(), anchor.asLong(), anchor.above(16).asLong()));
        SharedConstants.tryDetectVersion();
        root.putInt("DataVersion", SharedConstants.getCurrentVersion().dataVersion().version());
        return root;
    }

    private static CompoundTag claims(CompoundTag root) {
        return root.getCompoundOrEmpty("data").getCompoundOrEmpty("cardinal_components").getCompoundOrEmpty("goml:claims");
    }

    private static long checkSave(Path save, CompoundTag fixture, long previousTicks) throws IOException {
        var actual = claims(NbtIo.readCompressed(save, NbtAccounter.unlimitedHeap()));
        var expected = claims(fixture);
        if (!expected.get("PendingMaintenanceDrops").equals(actual.get("PendingMaintenanceDrops"))) {
            throw new AssertionError("Pending drops changed in an unloaded chunk");
        }
        var records = actual.getListOrEmpty("Claims");
        if (records.size() != 1) throw new AssertionError("Expected one saved claim, found " + records.size());
        var claim = records.getCompoundOrEmpty(0);
        var original = expected.getListOrEmpty("Claims").getCompoundOrEmpty(0);
        for (String key : List.of("Owners", "Trusted", "Pos", "Box", "Type", "Augments")) {
            if (!original.get(key).equals(claim.get(key))) throw new AssertionError("Changed claim field " + key);
        }
        var maintenance = claim.getCompoundOrEmpty("Maintenance");
        var items = maintenance.getListOrEmpty("Items");
        var slot = items.getCompoundOrEmpty(0);
        var stack = slot.getCompoundOrEmpty("Stack");
        if (items.size() != 1 || slot.getIntOr("Slot", -1) != 3 || stack.getIntOr("count", 0) != 7
                || !"minecraft:diamond".equals(stack.getStringOr("id", ""))) {
            throw new AssertionError("Expected seven diamonds in slot 3 after one payment, found " + items);
        }
        long ticks = maintenance.getLongOr("RemainingTicks", 0);
        if (ticks <= 0 || ticks >= previousTicks || maintenance.getBooleanOr("Overdue", true)) {
            throw new AssertionError("Maintenance countdown did not advance: " + maintenance);
        }
        System.out.println("Verified saved claim with " + ticks + " ticks remaining.");
        return ticks;
    }
}
