package draylar.goml.block.augment;

import draylar.goml.GetOffMyLawn;
import draylar.goml.api.Claim;
import draylar.goml.api.ClaimUtils;
import draylar.goml.block.ClaimAugmentBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

public class RadarAugmentBlock extends ClaimAugmentBlock {
    public RadarAugmentBlock(Properties settings, String texture) {
        super(settings, texture);
    }

    @Override
    public void onPlayerEnter(Claim claim, Player player) {
        if (!(player instanceof ServerPlayer visitor) || claim.hasPermission(player) || ClaimUtils.isInAdminMode(player)) {
            return;
        }

        var message = GetOffMyLawn.CONFIG.prefix(Component.translatable("text.goml.radar.alert",
                player.getName().copy().withStyle(ChatFormatting.WHITE),
                Component.literal(claim.getOrigin().toShortString()).withStyle(ChatFormatting.WHITE),
                Component.literal(claim.getWorld().toString()).withStyle(ChatFormatting.WHITE))
                .withStyle(ChatFormatting.YELLOW));

        for (var recipient : visitor.level().getServer().getPlayerList().getPlayers()) {
            if (claim.hasPermission(recipient)) {
                recipient.sendSystemMessage(message);
            }
        }
    }
}
