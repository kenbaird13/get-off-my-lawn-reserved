package draylar.goml.block.augment;

import draylar.goml.GetOffMyLawn;
import draylar.goml.api.Claim;
import draylar.goml.api.ClaimUtils;
import draylar.goml.block.SelectiveClaimAugmentBlock;
import io.github.ladysnake.pal.AbilitySource;
import io.github.ladysnake.pal.Pal;
import io.github.ladysnake.pal.VanillaAbilities;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;

public class HeavenWingsAugmentBlock extends SelectiveClaimAugmentBlock {

    public static final AbilitySource HEAVEN_WINGS = Pal.getAbilitySource("goml", "heaven_wings");

    public HeavenWingsAugmentBlock(Properties settings, String texture) {
        super("heaven_wings", settings, texture);
        ServerPlayConnectionEvents.JOIN.register((handler, packetSender, minecraftServer) -> {
            GetOffMyLawn.NEXT_TICK_TASK.add(() -> {
                if (!handler.isAcceptingMessages()) {
                    return;
                }

                if (canFly(handler.player, null)) {
                    return;
                }

                HEAVEN_WINGS.revokeFrom(handler.player, VanillaAbilities.ALLOW_FLYING);
            });
        });
    }

    @Override
    public void applyEffect(Player player) {
        if (!HEAVEN_WINGS.grants(player, VanillaAbilities.ALLOW_FLYING))
            HEAVEN_WINGS.grantTo(player, VanillaAbilities.ALLOW_FLYING);
    }

    @Override
    public void removeEffect(Player player) {
        if (HEAVEN_WINGS.grants(player, VanillaAbilities.ALLOW_FLYING))
            HEAVEN_WINGS.revokeFrom(player, VanillaAbilities.ALLOW_FLYING);
    }

    @Override
    public boolean ticks() {
        return true;
    }

    @Override
    public void playerTick(Claim claim, Player player) {
        // Group membership can change without a mutation to the claim's own trust list.
        reconcilePlayer(claim, player);
    }

    @Override
    public void onPlayerExit(Claim claim, Player player) {
        if (!canFly(player, claim)) {
            super.onPlayerExit(claim, player);
        }
    }

    private boolean canFly(Player player, Claim excludedClaim) {
        var bounds = player.getBoundingBox();
        return ClaimUtils.getActiveClaimsInBox(player.level(),
                        BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                        BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ).offset(1, 1, 1))
                .anyMatch(x -> x.getValue() != excludedClaim && x.getValue().hasAugment(this)
                        && x.getValue().getClaimBox().minecraftBox().intersects(bounds)
                        && canApply(x.getValue(), player));
    }
}
