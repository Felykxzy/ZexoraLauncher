package dev.zexora.engine;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;

/** Initial whitelist for geometry experiments, not permission to suppress vanilla rendering. */
public final class SectionEligibility {
 private SectionEligibility(){}
 public static boolean supports(BlockState state){
  if(state.isAir())return true;
  if(!state.isOpaqueFullCube() || !state.getFluidState().isEmpty() || state.hasBlockEntity())return false;
  return state.isOf(Blocks.STONE) || state.isOf(Blocks.COBBLESTONE) ||
         state.isOf(Blocks.DIRT) || state.isOf(Blocks.DEEPSLATE) ||
         state.isOf(Blocks.NETHERRACK);
 }
 public static boolean replacementReady(boolean eligible,boolean bufferReady,boolean neighborsReady,
                                        boolean lightingReady,boolean modelsReady,boolean fresh){
  return eligible && bufferReady && neighborsReady && lightingReady && modelsReady && fresh;
 }
}
