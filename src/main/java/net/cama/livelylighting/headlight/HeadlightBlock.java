package net.cama.livelylighting.headlight;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The headlight (0.13.0): a small lamp that hangs on any face of a block, as a button does (floor and ceiling too: a
 * searchlight), and shines a beam out of its lens along the way it faces, a Lively Lighting spot light given through Camafy's
 * {@code light.DynamicLights} ({@link Headlights}). A redstone signal switches it on and sets its brightness, 1 to 15 (or
 * full at any signal, or always on, by its settings); a dye colours it, mixed as on leather armour; a water bottle washes the
 * colour out; a click with an empty hand opens its settings (the focus, from a flood to a narrow spot, a tilt and turn of
 * up to 45 degrees, the redstone mode). Broken, it drops with its settings. It gives no light of the game's own: its lens
 * is drawn lit and the beam is the light, so it costs no light updates when its signal changes.
 */
public class HeadlightBlock extends FaceAttachedHorizontalDirectionalBlock implements EntityBlock, SimpleWaterloggedBlock {
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    private static final VoxelShape FLOOR = Block.box(3, 0, 3, 13, 8, 13);
    private static final VoxelShape CEILING = Block.box(3, 8, 3, 13, 16, 13);
    private static final VoxelShape NORTH = Block.box(3, 3, 8, 13, 13, 16);
    private static final VoxelShape SOUTH = Block.box(3, 3, 0, 13, 13, 8);
    private static final VoxelShape EAST = Block.box(0, 3, 3, 8, 13, 13);
    private static final VoxelShape WEST = Block.box(8, 3, 3, 16, 13, 13);

    public HeadlightBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACE, AttachFace.WALL).setValue(FACING, Direction.NORTH)
                .setValue(WATERLOGGED, false).setValue(LIT, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACE, FACING, WATERLOGGED, LIT);
    }

    // ---- where it points -------------------------------------------------------------------------------------------

    /** The way the lens faces: up on a floor, down from a ceiling, out of a wall. */
    public static Direction pointing(BlockState state) {
        return switch (state.getValue(FACE)) {
            case FLOOR -> Direction.UP;
            case CEILING -> Direction.DOWN;
            default -> state.getValue(FACING);
        };
    }

    /**
     * The headlight's own up, which its tilt turns toward: the sky for one on a wall; for one on a floor or a ceiling the
     * way its placer faced (the way a searchlight tips when tilted up).
     */
    public static Direction up(BlockState state) {
        return state.getValue(FACE) == AttachFace.WALL ? Direction.UP : state.getValue(FACING);
    }

    /** The beam's direction in the block's own coordinates: out of the lens, tilted and turned (unit length). */
    public static Vec3 beam(BlockState state, int tilt, int turn) {
        Direction f = pointing(state), u = up(state);
        double fx = f.getStepX(), fy = f.getStepY(), fz = f.getStepZ();
        double ux = u.getStepX(), uy = u.getStepY(), uz = u.getStepZ();
        // right = forward x up
        double rx = fy * uz - fz * uy, ry = fz * ux - fx * uz, rz = fx * uy - fy * ux;
        double t = Math.tan(Math.toRadians(tilt)), s = Math.tan(Math.toRadians(turn));
        Vec3 d = new Vec3(fx + ux * t + rx * s, fy + uy * t + ry * s, fz + uz * t + rz * s);
        return d.normalize();
    }

    /** Where the beam starts in the block's own coordinates: just in front of the lens. */
    public static Vec3 lens(BlockPos pos, BlockState state) {
        Direction f = pointing(state);
        return new Vec3(pos.getX() + 0.5 + f.getStepX() * 0.06, pos.getY() + 0.5 + f.getStepY() * 0.06, pos.getZ() + 0.5 + f.getStepZ() * 0.06);
    }

    // ---- placing and holding on ------------------------------------------------------------------------------------

    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        // held on by the middle of the face behind it, as a lantern is: posts, fences and walls hold one too
        Direction out = pointing(state);
        return Block.canSupportCenter(level, pos.relative(out.getOpposite()), out);
    }

    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        if (state == null) return null;
        boolean water = context.getLevel().getFluidState(context.getClickedPos()).getType() == Fluids.WATER;
        // lit as a plain headlight would be by the signal there; an item's own settings are read in setPlacedBy
        boolean lit = context.getLevel().getBestNeighborSignal(context.getClickedPos()) > 0;
        return state.setValue(WATERLOGGED, water).setValue(LIT, lit);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        // its settings came with the item (BlockEntityTag) before this: the signal and whether it is lit by them
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof HeadlightBlockEntity be) be.readSignal(true);
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        // placed by a command, a structure or a machine: the signal is read a tick later, never from inside the placing
        if (!level.isClientSide && !old.is(this)) level.scheduleTick(pos, this, 1);
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (level.getBlockEntity(pos) instanceof HeadlightBlockEntity be) be.readSignal(false);
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
        super.neighborChanged(state, level, pos, block, from, moving);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof HeadlightBlockEntity be) be.readSignal(false);
    }

    @Override
    public BlockState updateShape(BlockState state, Direction direction, BlockState neighbour, LevelAccessor level, BlockPos pos, BlockPos neighbourPos) {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        return super.updateShape(state, direction, neighbour, level, pos, neighbourPos);
    }

    @Override
    public FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (pointing(state)) {
            case UP -> FLOOR;
            case DOWN -> CEILING;
            case NORTH -> NORTH;
            case SOUTH -> SOUTH;
            case EAST -> EAST;
            case WEST -> WEST;
        };
    }

    // ---- clicks ----------------------------------------------------------------------------------------------------

    @Override
    @SuppressWarnings("deprecation")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof HeadlightBlockEntity be)) return InteractionResult.PASS;
        ItemStack held = player.getItemInHand(hand);
        if (held.getItem() instanceof DyeItem dye) {
            if (!player.mayBuild()) return InteractionResult.PASS;
            if (level instanceof ServerLevel server) {
                if (!net.camacraft.camafy.minigame.MatchPolicies.mayAlter(server, pos, player)) return InteractionResult.FAIL;
                HeadlightSettings s = be.settings().copy();
                if (!s.dye(dye.getDyeColor())) return InteractionResult.PASS;
                be.apply(s);
                if (!player.getAbilities().instabuild) held.shrink(1);
                level.playSound(null, pos, SoundEvents.DYE_USE, SoundSource.BLOCKS, 1.0f, 1.0f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (held.is(Items.POTION) && PotionUtils.getPotion(held) == Potions.WATER) {
            // a water bottle washes the colour out, as a cauldron washes leather
            if (!be.settings().coloured() || !player.mayBuild()) return InteractionResult.PASS;
            if (level instanceof ServerLevel server) {
                if (!net.camacraft.camafy.minigame.MatchPolicies.mayAlter(server, pos, player)) return InteractionResult.FAIL;
                HeadlightSettings s = be.settings().copy();
                s.colour = HeadlightSettings.NO_COLOUR;
                be.apply(s);
                player.setItemInHand(hand, ItemUtils.createFilledResult(held, player, new ItemStack(Items.GLASS_BOTTLE)));
                level.playSound(null, pos, SoundEvents.BOTTLE_EMPTY, SoundSource.BLOCKS, 1.0f, 1.0f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (hand == InteractionHand.MAIN_HAND && held.isEmpty()) {
            if (player instanceof ServerPlayer sp) HeadlightNet.open(sp, be);
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return InteractionResult.PASS;
    }

    // ---- the block entity ------------------------------------------------------------------------------------------

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HeadlightBlockEntity(pos, state);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable BlockGetter level, List<Component> tooltip, TooltipFlag flag) {
        HeadlightSettings s = HeadlightSettings.ofItem(stack);
        tooltip.add(Component.translatable("block.livelylighting.headlight.tooltip.beam", s.describeBeam()).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("block.livelylighting.headlight.tooltip.colour", s.describeColour()).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("block.livelylighting.headlight.mode." + s.mode.name().toLowerCase(java.util.Locale.ROOT)).withStyle(ChatFormatting.GRAY));
        if (s.tilt != 0 || s.turn != 0) {
            tooltip.add(Component.translatable("block.livelylighting.headlight.tooltip.aim", s.tilt, s.turn).withStyle(ChatFormatting.GRAY));
        }
    }
}
