package draylar.goml;

import draylar.goml.api.Augment;
import draylar.goml.api.Claim;
import draylar.goml.api.ClaimBox;
import draylar.goml.api.ClaimUtils;
import draylar.goml.api.group.PlayerGroup;
import draylar.goml.api.group.PlayerGroupProvider;
import draylar.goml.block.augment.HeavenWingsAugmentBlock;
import draylar.goml.block.entity.ClaimAugmentBlockEntity;
import draylar.goml.config.GOMLConfig;
import draylar.goml.config.MaintenanceRule;
import draylar.goml.other.StatusEnum;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import draylar.goml.registry.GOMLBlocks;
import io.github.ladysnake.pal.VanillaAbilities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

import java.nio.file.Files;
import java.util.Set;
import java.util.UUID;

/** Regression coverage for the five defects reproduced during the codebase review. */
public class ClaimRegressionTests {

    private static Claim claim(GameTestHelper h, UUID owner, BlockPos pos) {
        var claim = new Claim(h.getLevel().getServer(), Set.of(owner), Set.of(), pos);
        claim.internal_setWorld(h.getLevel().dimension().identifier());
        claim.internal_setType(GOMLBlocks.MAKESHIFT_CLAIM_ANCHOR.getFirst());
        claim.internal_setClaimBox(new ClaimBox(pos, 2, 2));
        return claim;
    }

    private static HeavenWingsAugmentBlock wings() {
        return (HeavenWingsAugmentBlock) GOMLBlocks.HEAVEN_WINGS.getFirst();
    }

    private static boolean hasFlight(Player player) {
        return HeavenWingsAugmentBlock.HEAVEN_WINGS.grants(player, VanillaAbilities.ALLOW_FLYING);
    }

    private static ServerPlayer occupant(GameTestHelper h, BlockPos pos) {
        var player = h.makeMockServerPlayerInLevel();
        player.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        return player;
    }

    private static void discardPlayer(ServerPlayer player) {
        player.closeContainer();
        HeavenWingsAugmentBlock.HEAVEN_WINGS.revokeFrom(player, VanillaAbilities.ALLOW_FLYING);
        player.discard();
    }

    private static void clickSettings(ServerPlayer player) {
        var menu = player.containerMenu;
        player.connection.handleContainerClick(new ServerboundContainerClickPacket(menu.containerId, menu.getStateId(),
                (short) 0, (byte) 0, ContainerInput.PICKUP, new Int2ObjectOpenHashMap<>(), net.minecraft.network.HashedStack.EMPTY));
    }

    @GameTest
    public void claimCommandsResolveOfflinePlayers(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        var pos = h.absolutePos(BlockPos.ZERO);
        var player = occupant(h, pos);
        var other = new NameAndId(UUID.randomUUID(), "OfflineOwner");
        server.services().nameToIdCache().add(other);
        var target = claim(h, player.getUUID(), pos);
        var component = GetOffMyLawn.CLAIM.get(level);
        component.add(target);
        try {
            var commands = server.getCommands();
            var source = player.createCommandSourceStack().withPermission(PermissionSet.ALL_PERMISSIONS);
            commands.performPrefixedCommand(source, "goml addowner " + other.name());
            h.assertTrue(target.isOwner(other.id()), "the name resolves to the cached owner");
            commands.performPrefixedCommand(source, "goml admin list " + other.name());
            h.assertTrue(player.containerMenu != player.inventoryMenu, "admin list opens for an offline owner");
            player.closeContainer();
            commands.performPrefixedCommand(source, "goml admin removeowner " + other.name());
            h.assertFalse(target.isOwner(other.id()), "removeowner updates the claim");
        } finally {
            component.remove(target);
            discardPlayer(player);
        }
        h.succeed();
    }

    @GameTest
    public void augmentLinksSurviveSaveAndRecoverLegacyData(GameTestHelper h) {
        var pos = h.absolutePos(BlockPos.ZERO);
        var target = claim(h, UUID.randomUUID(), pos);
        var augmentPos = pos.offset(4, 0, 0); // Chained augments can lie outside the claim's bounds.
        var parentPos = pos.offset(3, 0, 0);
        var state = GOMLBlocks.GREETER.getFirst().defaultBlockState();
        var component = GetOffMyLawn.CLAIM.get(h.getLevel());
        component.add(target);
        try {
            var augment = new ClaimAugmentBlockEntity(augmentPos, state);
            augment.setParent(parentPos, target);
            var saved = augment.saveWithoutMetadata(h.getLevel().registryAccess());
            h.assertValueEqual(saved.getLong("ParentPosition").orElseThrow(), parentPos.asLong(), "immediate parent saved");
            h.assertValueEqual(saved.getLong("ClaimPosition").orElseThrow(), pos.asLong(), "claim origin saved");

            for (boolean legacy : new boolean[] {false, true}) {
                var loaded = new ClaimAugmentBlockEntity(augmentPos, state);
                loaded.setLevel(h.getLevel());
                loaded.loadAdditional(TagValueInput.create(ProblemReporter.DISCARDING, h.getLevel().registryAccess(), legacy ? new CompoundTag() : saved));
                ClaimAugmentBlockEntity.tick(h.getLevel(), augmentPos, state, loaded);
                h.assertTrue(loaded.getClaim() == target, "saved world claim restores augment association, legacy=" + legacy);
                var resaved = loaded.saveWithoutMetadata(h.getLevel().registryAccess());
                h.assertTrue(resaved.contains("ParentPosition") && resaved.contains("ClaimPosition"), "recovered links persist");
            }
            h.assertFalse(target.isDestroyed(), "recovery preserves claim");
        } finally {
            component.remove(target);
        }
        h.succeed();
    }

    @GameTest
    public void orphanAugmentsHandleMissingReferences(GameTestHelper h) {
        var pos = h.absolutePos(BlockPos.ZERO);
        var state = GOMLBlocks.GREETER.getFirst().defaultBlockState();
        for (boolean parentOnly : new boolean[] {false, true}) {
            h.getLevel().setBlockAndUpdate(pos, state);
            var augment = (ClaimAugmentBlockEntity) h.getLevel().getBlockEntity(pos);
            var data = new CompoundTag();
            if (parentOnly) data.putLong("ParentPosition", pos.offset(1000, 0, 0).asLong());
            augment.loadAdditional(TagValueInput.create(ProblemReporter.DISCARDING, h.getLevel().registryAccess(), data));
            ClaimAugmentBlockEntity.tick(h.getLevel(), pos, state, augment);
            h.assertTrue(h.getLevel().getBlockState(pos).isAir(), "orphan removed without dereferencing a missing claim position");
        }
        h.succeed();
    }

    @GameTest
    public void geometryBoundsAgreeAndEastFaceMatchesProtection(GameTestHelper h) {
        var pos = h.absolutePos(new BlockPos(-4, 1, -3));
        for (boolean noShift : new boolean[] {false, true}) {
            var box = new ClaimBox(pos, 10, 7, noShift);
            var bounds = box.toBox();
            var area = box.minecraftBox();
            h.assertValueEqual(area.minX, (double) bounds.x1(), "minimum X");
            h.assertValueEqual(area.minY, (double) bounds.y1(), "minimum Y");
            h.assertValueEqual(area.minZ, (double) bounds.z1(), "minimum Z");
            h.assertValueEqual(area.maxX, (double) bounds.x2(), "maximum X");
            h.assertValueEqual(area.maxY, (double) bounds.y2(), "maximum Y");
            h.assertValueEqual(area.maxZ, (double) bounds.z2(), "maximum Z");
            var saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, h.getLevel().registryAccess());
            box.writeData(saved);
            h.assertValueEqual(ClaimBox.readData(TagValueInput.create(ProblemReporter.DISCARDING, h.getLevel().registryAccess(), saved.buildResult()), 1), box, "bounds survive a save/load");

            var visitor = occupant(h, new BlockPos(bounds.x2(), pos.getY(), pos.getZ()));
            var target = claim(h, UUID.randomUUID(), pos);
            target.internal_setClaimBox(box);
            var component = GetOffMyLawn.CLAIM.get(h.getLevel());
            component.add(target);
            try {
                target.addAugment(pos, wings());
                target.internal_updateChunkCount(h.getLevel());
                target.tick(h.getLevel());
                h.assertTrue(ClaimUtils.canModify(h.getLevel(), visitor.blockPosition(), visitor), "outer block is wilderness");
                h.assertFalse(hasFlight(visitor), "wilderness beyond the east face does not receive flight");
                h.assertFalse(ClaimUtils.canModify(h.getLevel(), visitor.blockPosition().west(), visitor), "last inner block remains protected");
            } finally {
                component.remove(target);
                discardPlayer(visitor);
            }
        }
        h.succeed();
    }

    @GameTest
    public void playerBlockInteractionsRespectActiveClaimBoundaries(GameTestHelper h) {
        var original = GetOffMyLawn.CONFIG;
        var level = h.getLevel();
        var origin = h.absolutePos(new BlockPos(0, 3, 0));
        var owner = UUID.randomUUID();
        var target = claim(h, owner, origin);
        var neighbor = claim(h, owner, origin.north());
        var inside = origin.east(2);
        var outside = inside.east();
        var player = occupant(h, inside.south());
        var component = GetOffMyLawn.CLAIM.get(level);
        try {
            GetOffMyLawn.CONFIG = new GOMLConfig();
            GetOffMyLawn.CONFIG.allowClaimOverlappingIfSameOwner = true;
            var rule = new MaintenanceRule("minecraft:diamond", 1);
            GetOffMyLawn.CONFIG.maintenance.put("makeshift", rule);
            player.setGameMode(GameType.SURVIVAL);
            level.setBlockAndUpdate(outside, Blocks.COBBLESTONE.defaultBlockState());
            component.add(target);
            h.assertValueEqual(ClaimUtils.getActiveClaimsAt(level, inside).count(), 1, "target block starts inside one active claim");
            h.assertTrue(ClaimUtils.getClaimsAt(level, outside).isEmpty(), "the clicked support block is in wilderness");

            assertBlockInteractions(h, player, inside, false, "untrusted visitor in an active claim");
            target.trust(player);
            assertBlockInteractions(h, player, inside, true, "trusted visitor in an active claim");
            target.untrust(player);

            for (long tick = 0; tick <= rule.intervalTicks(); tick++) target.tick(level);
            h.assertTrue(target.maintenance().isOverdue(), "the original claim expires");
            h.assertValueEqual(ClaimUtils.getClaimsAt(level, inside).count(), 1, "the expired claim remains indexed");
            assertBlockInteractions(h, player, inside, true, "untrusted visitor in an expired claim");

            component.add(neighbor);
            h.assertValueEqual(ClaimUtils.getClaimsAt(level, inside).count(), 2, "both claims cover the target block");
            h.assertTrue(neighbor.isProtectionActive(), "the overlapping claim is still active");
            h.assertTrue(ClaimUtils.getClaimsAt(level, outside).isEmpty(), "the clicked support is outside both claims");
            assertBlockInteractions(h, player, inside, false, "untrusted visitor in an active overlap");
        } finally {
            component.remove(neighbor);
            component.remove(target);
            level.removeBlock(inside, false);
            level.removeBlock(outside, false);
            discardPlayer(player);
            GetOffMyLawn.CONFIG = original;
        }
        h.succeed();
    }

    private static void assertBlockInteractions(GameTestHelper h, ServerPlayer player, BlockPos inside,
                                                boolean allowed, String scenario) {
        var level = h.getLevel();
        level.setBlockAndUpdate(inside, Blocks.COBBLESTONE.defaultBlockState());
        player.gameMode.destroyBlock(inside);
        h.assertTrue(allowed ? level.getBlockState(inside).isAir() : level.getBlockState(inside).is(Blocks.COBBLESTONE),
                "block break has the expected result for " + scenario);

        level.removeBlock(inside, false);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_PLANKS, 2));
        var outside = inside.east();
        var hit = new BlockHitResult(Vec3.atCenterOf(outside).add(-0.5, 0, 0), Direction.WEST, outside, false);
        player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        h.assertTrue(allowed ? level.getBlockState(inside).is(Blocks.OAK_PLANKS) : level.getBlockState(inside).isAir(),
                "placement from the wilderness face has the expected result for " + scenario);
        h.assertValueEqual(player.getMainHandItem().getCount(), allowed ? 1 : 2,
                "only successful placement consumes an item for " + scenario);
    }

    @GameTest
    public void flightReconcilesOwnershipTrustAndConfiguration(GameTestHelper h) {
        var original = GetOffMyLawn.CONFIG;
        var pos = h.absolutePos(BlockPos.ZERO);
        var player = occupant(h, pos);
        var target = claim(h, UUID.randomUUID(), pos);
        try {
            GetOffMyLawn.CONFIG = new GOMLConfig();
            target.setData(wings().key, StatusEnum.TargetPlayer.TRUSTED);
            target.addAugment(pos, wings());
            target.internal_updateChunkCount(h.getLevel());
            target.trust(player);
            target.tick(h.getLevel());
            h.assertTrue(hasFlight(player), "trusted visitor receives flight");
            target.untrust(player);
            h.assertFalse(hasFlight(player), "untrust immediately revokes flight");
            target.tick(h.getLevel());
            h.assertFalse(hasFlight(player), "following tick does not restore ineligible flight");
            target.trust(player);
            h.assertTrue(hasFlight(player), "trust restores flight without re-entry");
            target.addOwner(player);
            target.untrust(player);
            h.assertTrue(hasFlight(player), "owner remains eligible after direct trust removal");
            target.removeOwner(player.getUUID());
            h.assertFalse(hasFlight(player), "ownership removal revokes last eligibility");
            target.setData(wings().key, StatusEnum.TargetPlayer.EVERYONE);
            h.assertTrue(hasFlight(player), "mode change restores eligible occupant");
            GetOffMyLawn.CONFIG.enabledAugments.put(wings(), false);
            target.configurationChanged(true);
            h.assertFalse(hasFlight(player), "disabling the augment revokes its grant");
            GetOffMyLawn.CONFIG.enabledAugments.put(wings(), true);
            target.configurationChanged(true);
            h.assertTrue(hasFlight(player), "re-enabling restores flight without re-entry");
        } finally {
            target.invalidateMenus();
            discardPlayer(player);
            GetOffMyLawn.CONFIG = original;
        }
        h.succeed();
    }

    @GameTest
    public void settingsUpdateOccupantsAndPreserveOverlappingFlight(GameTestHelper h) {
        var original = GetOffMyLawn.CONFIG;
        var pos = h.absolutePos(BlockPos.ZERO);
        var operator = occupant(h, pos);
        var trusted = occupant(h, pos);
        var visitor = occupant(h, pos);
        var target = claim(h, operator.getUUID(), pos);
        var neighbor = claim(h, UUID.randomUUID(), pos.east());
        var component = GetOffMyLawn.CLAIM.get(h.getLevel());
        try {
            GetOffMyLawn.CONFIG = new GOMLConfig();
            component.add(target);
            component.add(neighbor);
            target.trust(trusted);
            target.addAugment(pos, wings());
            target.internal_updateChunkCount(h.getLevel());
            target.tick(h.getLevel());
            h.assertTrue(hasFlight(operator) && hasFlight(trusted) && hasFlight(visitor), "everyone initially receives flight");
            wings().openSettings(target, operator, null);
            clickSettings(operator); // EVERYONE -> TRUSTED
            h.assertValueEqual(target.getData(wings().key), StatusEnum.TargetPlayer.TRUSTED, "click packet changes the mode");
            h.assertTrue(hasFlight(operator) && hasFlight(trusted), "both eligible occupants retain flight");
            h.assertFalse(hasFlight(visitor), "settings change updates the visitor, not just the operator");
            clickSettings(operator); // TRUSTED -> UNTRUSTED
            h.assertFalse(hasFlight(operator) || hasFlight(trusted), "both trusted occupants lose flight");
            h.assertTrue(hasFlight(visitor), "untrusted occupant receives flight immediately");

            neighbor.addAugment(pos.east(), wings());
            neighbor.internal_updateChunkCount(h.getLevel());
            neighbor.tick(h.getLevel());
            clickSettings(operator); // UNTRUSTED -> DISABLED
            h.assertTrue(hasFlight(operator) && hasFlight(trusted) && hasFlight(visitor), "other eligible claim preserves every overlapping grant");
            visitor.setPos(neighbor.getClaimBox().minecraftBox().minX - 0.1, pos.getY() + 0.5, pos.getZ() + 0.5);
            target.setData(wings().key, StatusEnum.TargetPlayer.EVERYONE);
            target.setData(wings().key, StatusEnum.TargetPlayer.DISABLED);
            h.assertTrue(hasFlight(visitor), "neighbor grant survives when only the player's body intersects it");
            neighbor.removeAugment(pos.east());
            h.assertFalse(hasFlight(operator) || hasFlight(trusted) || hasFlight(visitor), "removing the last qualifying augment revokes flight");
        } finally {
            target.invalidateMenus();
            component.remove(target);
            component.remove(neighbor);
            discardPlayer(operator);
            discardPlayer(trusted);
            discardPlayer(visitor);
            GetOffMyLawn.CONFIG = original;
        }
        h.succeed();
    }

    @GameTest
    public void flightFollowsTeamMembershipChanges(GameTestHelper h) {
        var pos = h.absolutePos(BlockPos.ZERO);
        var player = occupant(h, pos);
        var server = h.getLevel().getServer();
        var scoreboard = server.getScoreboard();
        var team = scoreboard.addPlayerTeam("flight_" + UUID.randomUUID().toString().substring(0, 8));
        var group = PlayerGroupProvider.getGroup(server, new PlayerGroup.Key("minecraft_team", team.getName()));
        var target = claim(h, UUID.randomUUID(), pos);
        server.services().nameToIdCache().add(player.nameAndId());
        try {
            target.setData(wings().key, StatusEnum.TargetPlayer.TRUSTED);
            target.trust(group);
            target.addAugment(pos, wings());
            target.internal_updateChunkCount(h.getLevel());
            target.tick(h.getLevel());
            h.assertFalse(hasFlight(player), "nonmember cannot fly");
            scoreboard.addPlayerToTeam(player.getGameProfile().name(), team);
            target.tick(h.getLevel());
            h.assertTrue(hasFlight(player), "new group member receives flight without re-entry");
            scoreboard.removePlayerFromTeam(player.getGameProfile().name(), team);
            target.tick(h.getLevel());
            h.assertFalse(hasFlight(player), "departing group member loses flight without re-entry");
        } finally {
            target.untrust(group);
            scoreboard.removePlayerTeam(team);
            discardPlayer(player);
        }
        h.succeed();
    }

    @GameTest
    public void unloadCleanupIsIdempotentAndAllowsReentry(GameTestHelper h) {
        var pos = h.absolutePos(BlockPos.ZERO);
        var player = occupant(h, pos);
        var target = claim(h, player.getUUID(), pos);
        int[] calls = new int[2];
        var augment = new Augment() {
            @Override public void onPlayerEnter(Claim claim, Player occupant) { if (occupant == player) calls[0]++; }
            @Override public void onPlayerExit(Claim claim, Player occupant) { if (occupant == player) calls[1]++; }
        };
        try {
            target.addAugment(pos, augment);
            target.internal_updateChunkCount(h.getLevel());
            target.tick(h.getLevel());
            h.assertValueEqual(calls[0], 1, "initial entry");
            var bounds = target.getClaimBox();
            target.internal_setClaimBox(new ClaimBox(pos.offset(1000000, 0, 1000000), 1, 1));
            target.internal_updateChunkCount(h.getLevel());
            target.internal_updateChunkCount(h.getLevel());
            h.assertValueEqual(calls[1], 1, "repeated unloaded cleanup exits exactly once");
            target.internal_setClaimBox(bounds);
            target.internal_updateChunkCount(h.getLevel());
            target.tick(h.getLevel());
            h.assertValueEqual(calls[0], 2, "same player re-enters after processing resumes");

            target.removeAugment(pos);
            target.internal_setClaimBox(new ClaimBox(pos.offset(1000000, 0, 1000000), 1, 1));
            target.internal_updateChunkCount(h.getLevel());
            target.addAugment(pos, augment);
            h.assertValueEqual(calls[0], 2, "empty-augment cleanup leaves no stale occupants for newly added augments");
            target.destroy();
            h.assertValueEqual(calls[1], 2, "destruction after cleanup does not repeat exits");
        } finally {
            discardPlayer(player);
        }
        h.succeed();
    }

    @GameTest
    public void configurationFileLoading(GameTestHelper h) throws Exception {
        var path = Files.createTempFile("goml-config-regression-", ".json");
        try {
            var malformed = "{broken";
            Files.writeString(path, malformed);
            var result = GOMLConfig.load(path, false);
            h.assertFalse(result.valid(), "malformed file rejected when loading a reload candidate");
            h.assertTrue(result.config() == null, "malformed file produces no reload candidate");
            h.assertValueEqual(Files.readString(path), malformed, "malformed file is preserved for correction");

            var startup = GOMLConfig.load(path, true).config();
            h.assertTrue(startup.maintenance.keySet().containsAll(GOMLConfig.MAINTENANCE_TIERS)
                    && startup.maintenance.values().stream().allMatch(rule -> rule.isExempt()), "malformed startup file exempts every tier");

            var partial = "{\"maintenance\":{\"makeshift\":null}}";
            Files.writeString(path, partial);
            var fallback = GOMLConfig.load(path, true).config();
            h.assertTrue(fallback.maintenance.get("makeshift").isExempt(), "bad startup tier exempt");
            h.assertFalse(fallback.maintenance.get("reinforced").isExempt(), "good startup tier retained");
            h.assertValueEqual(Files.readString(path), partial, "partial startup fallback preserves submitted input");
        } finally {
            Files.deleteIfExists(path);
        }
        h.succeed();
    }

    @GameTest
    public void restoredGroupTrustIsReadOnlyAndRemovedWithTeam(GameTestHelper h) {
        var server = h.getLevel().getServer();
        var scoreboard = server.getScoreboard();
        var team = scoreboard.addPlayerTeam("trust_" + UUID.randomUUID().toString().substring(0, 8));
        var key = new PlayerGroup.Key("minecraft_team", team.getName());
        var group = PlayerGroupProvider.getGroup(server, key);
        var original = claim(h, UUID.randomUUID(), h.absolutePos(BlockPos.ZERO));
        var saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, h.getLevel().registryAccess());
        original.trust(group);
        original.writeData(saved);
        original.untrust(group);
        var restored = Claim.readData(server, TagValueInput.create(ProblemReporter.DISCARDING, h.getLevel().registryAccess(), saved.buildResult()), 1);
        restored.internal_setWorld(h.getLevel().dimension().identifier());
        var unresolved = Claim.readData(server, TagValueInput.create(ProblemReporter.DISCARDING, h.getLevel().registryAccess(), saved.buildResult()), 1);
        unresolved.internal_setWorld(h.getLevel().dimension().identifier());
        unresolved.internal_setClaimBox(new ClaimBox(original.getOrigin().east(10), 2, 2));
        var component = GetOffMyLawn.CLAIM.get(h.getLevel());
        component.add(restored);
        component.add(unresolved);
        try {
            h.assertTrue(restored.getGroups().contains(group), "restored team trust resolves");
            boolean immutable = false;
            try { restored.getGroups().clear(); }
            catch (UnsupportedOperationException expected) { immutable = true; }
            h.assertTrue(immutable, "callers cannot bypass claim mutations through the group collection");
            // Cache associations also cover resolved claims that are temporarily outside the spatial index.
            component.remove(restored);
            scoreboard.removePlayerTeam(team);
            h.assertFalse(restored.getGroups().contains(group), "team deletion reaches restored resolved claims");
            h.assertTrue(unresolved.getGroups().isEmpty(), "team deletion clears unresolved saved keys");
            var resaved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, h.getLevel().registryAccess());
            unresolved.writeData(resaved);
            h.assertTrue(resaved.buildResult().getListOrEmpty("TrustedGroups").isEmpty(), "deleted group trust cannot return on another restart");
        } finally {
            restored.untrust(group);
            unresolved.untrust(key);
            component.remove(restored);
            component.remove(unresolved);
            if (scoreboard.getPlayerTeam(team.getName()) != null) scoreboard.removePlayerTeam(team);
        }
        h.succeed();
    }
}
