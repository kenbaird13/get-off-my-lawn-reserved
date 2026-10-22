package draylar.goml.block.entity;

import com.jamieswhiteshirt.rtree3i.Entry;
import com.jamieswhiteshirt.rtree3i.Selection;
import draylar.goml.GetOffMyLawn;
import draylar.goml.api.Augment;
import draylar.goml.api.Claim;
import draylar.goml.api.ClaimBox;
import draylar.goml.api.ClaimUtils;
import draylar.goml.registry.GOMLEntities;
import eu.pb4.polymer.core.api.utils.PolymerObject;
import org.jetbrains.annotations.Nullable;

import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import draylar.goml.other.nbt.NbtInput;
import draylar.goml.other.nbt.NbtOutput;

public class ClaimAugmentBlockEntity extends BlockEntity implements PolymerObject {

    private static final String PARENT_POSITION_KEY = "ParentPosition";
    private static final String CLAIM_POSITION_KEY = "ClaimPosition";
    private BlockPos parentPosition;
    private BlockPos claimPosition;
    private Augment augment;
    @Nullable
    private Claim claim;

    public ClaimAugmentBlockEntity(BlockPos pos, BlockState state) {
        super(GOMLEntities.CLAIM_AUGMENT, pos, state);
    }

    public static <T extends BlockEntity> void tick(Level world, BlockPos pos, BlockState state, T baseBlockEntity) {
        if (world instanceof ServerLevel && baseBlockEntity instanceof ClaimAugmentBlockEntity entity) {
            // Parent is null and parent position is not null, assume we are just loading the augment from tags.
            if (entity.claim == null) {
                Selection<Entry<ClaimBox, Claim>> claims = null;

                if (entity.claimPosition != null) {
                    claims = ClaimUtils.getClaimsWithOrigin(world, entity.claimPosition);
                } else if (entity.parentPosition != null) {
                    claims = ClaimUtils.getClaimsAt(world, entity.parentPosition)
                            .filter(x -> x.getValue().getAugments().get(pos) == entity.getAugment());
                }

                // Older saves omitted both links. The world claim record still owns the augment positions.
                if (entity.claimPosition == null && (claims == null || claims.isEmpty())) {
                    claims = ClaimUtils.getClaimsInDimension(world)
                            .filter(x -> x.getValue().getAugments().get(pos) == entity.getAugment());
                }

                if (claims != null) {
                    if (claims.isNotEmpty()) {
                        entity.claim = claims.collect(Collectors.toList()).get(0).getValue();
                        entity.claimPosition = entity.claim.getOrigin();
                        if (entity.parentPosition == null) entity.parentPosition = entity.claimPosition;
                        entity.setChanged();
                    } else {
                        GetOffMyLawn.LOGGER.warn("An augment at {} could not find its claim at {} (parent {}). Removing it.",
                                pos, entity.claimPosition, entity.parentPosition);
                        world.destroyBlock(pos, true);
                        return;
                    }
                } else {
                    GetOffMyLawn.LOGGER.warn(String.format("An augment at %s has an invalid parent and parent position! Removing now.", entity.worldPosition.toString()));
                    world.destroyBlock(pos, true);
                    return;
                }
            } else {
                if (entity.claim.isDestroyed()) {
                    world.destroyBlock(pos, true);
                }
            }
        }
    }


    @Override
    protected void saveAdditional(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        var view = new NbtOutput(tag, registries);
        if (parentPosition != null) view.putLong(PARENT_POSITION_KEY, parentPosition.asLong());
        if (claimPosition != null) view.putLong(CLAIM_POSITION_KEY, claimPosition.asLong());
    }

    @Override
    public void loadAdditional(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        var view = new NbtInput(tag, registries);
        this.claim = null;
        this.claimPosition = view.getLong(CLAIM_POSITION_KEY).map(BlockPos::of).orElse(null);

        this.parentPosition = view.getLong(PARENT_POSITION_KEY).map(BlockPos::of).orElse(null);

        if (this.augment == null) {
            if (getBlockState().getBlock() instanceof Augment) {
                initialize((Augment) getBlockState().getBlock());
            }
        }

        super.loadAdditional(tag, registries);
    }

    public void remove() {
        if (this.claim != null) {
            claim.removeAugment(worldPosition);
        }
    }

    public void setParent(BlockPos pos, Claim claim) {
        this.parentPosition = pos;
        this.claimPosition = claim.getOrigin();
        this.claim = claim;
        claim.addAugment(this.worldPosition, this.getAugment());
        setChanged();
    }

    public void initialize(Augment augment) {
        this.augment = augment;
    }

    public Augment getAugment() {
        if (this.augment != null) {
            return augment;
        } else {
            return this.getBlockState().getBlock() instanceof Augment augment ? augment : Augment.noop();
        }
    }

    @Nullable
    public Claim getClaim() {
        return this.claim;
    }
}
