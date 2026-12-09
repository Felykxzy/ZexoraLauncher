package dev.zexora.engine;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;

/** Initial whitelist for geometry experiments, not permission to suppress vanilla rendering. */
public final class SectionEligibility {
 private SectionEligibility(){}
 public static boolean supports(BlockState state){
  if(state.isAir())return true;
  // Any opaque full cube without fluid or block entity: grass, logs, planks, ores, and so on.
  // Sections with anything else (leaves, plants, water, chests) stay fully vanilla.
  return state.isOpaqueFullCube() && state.getFluidState().isEmpty() && !state.hasBlockEntity();
 }
 public static boolean replacementReady(boolean eligible,boolean bufferReady,boolean neighborsReady,
                                        boolean lightingReady,boolean modelsReady,boolean fresh){
  return eligible && bufferReady && neighborsReady && lightingReady && modelsReady && fresh;
 }
}
