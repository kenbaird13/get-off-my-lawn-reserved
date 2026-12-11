package draylar.goml;

import com.mojang.authlib.GameProfile;
import draylar.goml.api.Claim;
import draylar.goml.api.ClaimBox;
import draylar.goml.api.group.PlayerGroup;
import draylar.goml.api.group.PlayerGroupProvider;
import draylar.goml.config.GOMLConfig;
import draylar.goml.registry.GOMLBlocks;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class RadarTests implements FabricGameTest {
    @Override
    public void invokeTestMethod(GameTestHelper h, java.lang.reflect.Method method) {
        TestEnvironment.initializeServices(h.getLevel().getServer());
        FabricGameTest.super.invokeTestMethod(h, method);
    }

    /** Capture the actual chat delivery while recipients live outside the claim's world player list. */
    private static final class Recipient extends ServerPlayer {
        private final List<Component> messages = new ArrayList<>();

        private Recipient(ServerLevel level, String name) {
            super(level.getServer(), level, new GameProfile(UUID.randomUUID(), name), ClientInformation.createDefault());
        }

        @Override
        public void sendSystemMessage(Component message) {
            messages.add(message);
        }
    }

    private static Claim claim(GameTestHelper h, ServerPlayer owner, BlockPos pos) {
        var claim = new Claim(h.getLevel().getServer(), Set.of(owner.getUUID()), Set.of(), pos);
        claim.internal_setWorld(h.getLevel().dimension().location());
        claim.internal_setType(GOMLBlocks.MAKESHIFT_CLAIM_ANCHOR.getFirst());
        claim.internal_setClaimBox(new ClaimBox(pos, 2, 2));
        claim.addAugment(pos.above(), GOMLBlocks.RADAR.getFirst());
        claim.internal_updateChunkCount(h.getLevel());
        return claim;
    }

    private static void move(ServerPlayer visitor, BlockPos pos, Claim claim, GameTestHelper h) {
        visitor.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        claim.tick(h.getLevel());
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void alertsReachAllAuthorizedPlayersOncePerEntry(GameTestHelper h) {
        var original = GetOffMyLawn.CONFIG;
        var server = h.getLevel().getServer();
        var owner = new Recipient(server.getLevel(Level.NETHER), "RadarOwner");
        var coOwner = new Recipient(h.getLevel(), "RadarCoOwner");
        var trusted = new Recipient(h.getLevel(), "RadarTrusted");
        var member = new Recipient(h.getLevel(), "RadarMember");
        var stranger = new Recipient(h.getLevel(), "RadarStranger");
        var recipients = List.of(owner, coOwner, trusted, member, stranger);
        var online = server.getPlayerList().getPlayers();
        var visitor = h.makeMockServerPlayerInLevel();
        var pos = h.absolutePos(BlockPos.ZERO);
        var scoreboard = server.getScoreboard();
        var team = scoreboard.addPlayerTeam("radar_test");
        server.getProfileCache().add(member.getGameProfile());
        scoreboard.addPlayerToTeam(member.getScoreboardName(), team);
        var group = PlayerGroupProvider.get("minecraft_team").fromKey(server,
                new PlayerGroup.Key("minecraft_team", team.getName()));
        Claim target = null;
        try {
            GetOffMyLawn.CONFIG = new GOMLConfig();
            target = claim(h, owner, pos);
            target.addOwner(coOwner);
            target.trust(owner); // Multiple ways of having access must still yield one notification.
            target.trust(trusted);
            target.trust(group);
            online.addAll(recipients);

            move(visitor, pos.offset(6, 0, 0), target, h);
            move(visitor, pos, target, h);
            target.tick(h.getLevel());
            for (var recipient : List.of(owner, coOwner, trusted, member)) {
                h.assertValueEqual(recipient.messages.size(), 1, "one alert for every authorized online recipient");
                var text = recipient.messages.getFirst().getString();
                h.assertTrue(text.contains(visitor.getName().getString()) && text.contains(pos.toShortString())
                        && text.contains(target.getWorld().toString()), "alert identifies the visitor, claim, and dimension");
            }
            h.assertTrue(stranger.messages.isEmpty(), "untrusted players do not receive claim alerts");

            move(visitor, pos.offset(6, 0, 0), target, h);
            move(visitor, pos, target, h);
            h.assertValueEqual(owner.messages.size(), 2, "leaving and re-entering produces another alert");
            for (var allowed : List.of(owner, coOwner, trusted, member)) {
                GOMLBlocks.RADAR.getFirst().onPlayerEnter(target, allowed);
            }
            h.assertValueEqual(owner.messages.size(), 2, "owner, trusted player, and trusted group entries are silent");
            target.untrust(trusted);
            target.untrust(group);
            move(visitor, pos.offset(6, 0, 0), target, h);
            move(visitor, pos, target, h);
            h.assertValueEqual(owner.messages.size(), 3, "owners still receive alerts after trust changes");
            h.assertValueEqual(trusted.messages.size(), 2, "revoked direct trust immediately stops delivery");
            h.assertValueEqual(member.messages.size(), 2, "revoked group trust immediately stops delivery");
        } finally {
            online.removeAll(recipients);
            if (target != null) target.untrust(group);
            scoreboard.removePlayerTeam(team);
            visitor.discard();
            GetOffMyLawn.CONFIG = original;
        }
        h.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void permissionChangesAndInactiveClaimsDoNotSendFalseAlerts(GameTestHelper h) {
        var original = GetOffMyLawn.CONFIG;
        var owner = new Recipient(h.getLevel(), "RadarOwner");
        var online = h.getLevel().getServer().getPlayerList().getPlayers();
        var visitor = h.makeMockServerPlayerInLevel();
        var pos = h.absolutePos(BlockPos.ZERO);
        try {
            GetOffMyLawn.CONFIG = new GOMLConfig();
            var target = claim(h, owner, pos);
            online.add(owner);
            target.trust(visitor);
            move(visitor, pos, target, h);
            target.untrust(visitor);
            target.tick(h.getLevel());
            h.assertTrue(owner.messages.isEmpty(), "trust changes inside the claim do not count as an entry");
            move(visitor, pos.offset(6, 0, 0), target, h);
            move(visitor, pos, target, h);
            h.assertValueEqual(owner.messages.size(), 1, "a newly untrusted player alerts on their next entry");

            GetOffMyLawn.CONFIG.enabledAugments.put(GOMLBlocks.RADAR.getFirst(), false);
            target.configurationChanged(true);
            move(visitor, pos.offset(6, 0, 0), target, h);
            move(visitor, pos, target, h);
            h.assertValueEqual(owner.messages.size(), 1, "disabled Radar is silent");
            GetOffMyLawn.CONFIG.enabledAugments.put(GOMLBlocks.RADAR.getFirst(), true);
            target.configurationChanged(true);
            target.tick(h.getLevel());
            h.assertValueEqual(owner.messages.size(), 1, "re-enabling Radar does not repeat an occupant's entry");

            for (long i = 0; i <= target.maintenanceRule().intervalTicks(); i++) target.maintenance().tick(target.maintenanceRule());
            target.maintenanceChanged();
            h.assertFalse(target.isProtectionActive(), "claim is overdue");
            move(visitor, pos.offset(6, 0, 0), target, h);
            move(visitor, pos, target, h);
            h.assertValueEqual(owner.messages.size(), 1, "overdue claims do not send Radar alerts");
        } finally {
            online.remove(owner);
            visitor.discard();
            GetOffMyLawn.CONFIG = original;
        }
        h.succeed();
    }
}
