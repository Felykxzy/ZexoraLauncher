package dev.zexora.engine;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.fluid.Fluid;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockRenderView;
import net.minecraft.client.color.world.BiomeColors;

/**
 * Native mesher for water and lava, written after vanilla's fluid renderer: corner heights are averaged from the
 * neighbouring fluid cells, the top is shaped by them, and faces toward a solid full square or the same fluid are
 * skipped. Coordinates are world coordinates, so the output joins the other layers of a section the same way.
 * Not done yet: flow direction (vanilla rotates the flow texture and tilts the surface), dynamic update through
 * the section snapshot is handled by the probe, and sorting (see WorldMeshPreview).
 */
public final class FluidMesher {
 private FluidMesher() {}
 /** Quads emitted so far, per fluid (counted when a section is built). Shown in the stats log. */
 public static final java.util.concurrent.atomic.AtomicLong WATER_QUADS = new java.util.concurrent.atomic.AtomicLong();
 public static final java.util.concurrent.atomic.AtomicLong LAVA_QUADS = new java.util.concurrent.atomic.AtomicLong();

 /** Adds the fluid faces of one 16x16x16 section starting at world block (bx, by, bz). Returns the quad count. */
 public static int build(BlockRenderView world, int bx, int by, int bz, BufferBuilder out) {
  int quads = 0;
  var pos = new BlockPos.Mutable();
  for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
   pos.set(bx + x, by + y, bz + z);
   FluidState fs = world.getFluidState(pos);
   if (fs.isEmpty()) continue;
   Fluid target = targetOf(fs.getFluid());
   if (target == null) continue;
   int made = cell(world, pos.toImmutable(), fs, target, out);
   quads += made;
   (target == Fluids.WATER ? WATER_QUADS : LAVA_QUADS).addAndGet(made);
  }
  return quads;
 }

 /** Water (still or flowing) maps to the water texture, lava to lava. Other fluids are not handled here. */
 private static Fluid targetOf(Fluid fluid) {
  if (fluid.matchesType(Fluids.WATER)) return Fluids.WATER;
  if (fluid.matchesType(Fluids.LAVA)) return Fluids.LAVA;
  return null;
 }

 private static int cell(BlockRenderView world, BlockPos pos, FluidState fs, Fluid target, BufferBuilder out) {
  int x = pos.getX(), y = pos.getY(), z = pos.getZ();
  boolean water = target == Fluids.WATER;
  boolean still = fs.isStill();
  var stillSprite = sprite(water ? "water_still" : "lava_still");
  var flowSprite = sprite(water ? "water_flow" : "lava_flow");
  int rgb = water ? BiomeColors.getWaterColor(world, pos) : 0xFFFFFF;
  BlockPos up = pos.up();
  boolean sameAbove = world.getFluidState(up).getFluid().matchesType(target);

  // Top corners (x,z) -> height above y. A same fluid above makes the whole top full height.
  float h00 = sameAbove ? 1f : corner(world, x, y, z, target);
  float h10 = sameAbove ? 1f : corner(world, x + 1, y, z, target);
  float h01 = sameAbove ? 1f : corner(world, x, y, z + 1, target);
  float h11 = sameAbove ? 1f : corner(world, x + 1, y, z + 1, target);

  int light = WorldRenderer.getLightmapCoordinates(world, up);
  int quads = 0;
  if (!sameAbove && !covered(world, up, Direction.DOWN)) {
   Sprite s = still ? stillSprite : flowSprite;
   quads += quad(out, s, rgb, light, 0f, 1f, 0f,
     new double[][]{{x, y + h00, z}, {x, y + h01, z + 1}, {x + 1, y + h11, z + 1}, {x + 1, y + h10, z}},
     new float[][]{{0, 0}, {0, 1}, {1, 1}, {1, 0}});
  }
  // Bottom: only when the block below is not solid and not the same fluid.
  BlockPos down = pos.down();
  if (!world.getFluidState(down).getFluid().matchesType(target) && !covered(world, down, Direction.UP)) {
   quads += quad(out, stillSprite, rgb, WorldRenderer.getLightmapCoordinates(world, down), 0f, -1f, 0f,
     new double[][]{{x, y, z}, {x + 1, y, z}, {x + 1, y, z + 1}, {x, y, z + 1}},
     new float[][]{{0, 0}, {1, 0}, {1, 1}, {0, 1}});
  }
  // Sides, one per horizontal direction. Each side's top edge follows the two corner heights of that edge.
  quads += side(world, out, flowSprite, rgb, target, pos, Direction.NORTH, h00, h10, light);
  quads += side(world, out, flowSprite, rgb, target, pos, Direction.SOUTH, h01, h11, light);
  quads += side(world, out, flowSprite, rgb, target, pos, Direction.WEST, h00, h01, light);
  quads += side(world, out, flowSprite, rgb, target, pos, Direction.EAST, h10, h11, light);
  return quads;
 }

 private static int side(BlockRenderView world, BufferBuilder out, Sprite s, int rgb, Fluid target, BlockPos pos,
   Direction dir, float hA, float hB, int lightUnused) {
  BlockPos n = pos.offset(dir);
  if (world.getFluidState(n).getFluid().matchesType(target)) return 0;
  if (covered(world, n, dir.getOpposite())) return 0;
  int x = pos.getX(), y = pos.getY(), z = pos.getZ();
  int light = WorldRenderer.getLightmapCoordinates(world, n);
  double[][] p;
  float[][] uv;
  switch (dir) {
   case NORTH -> { // z face, corners (x,z) and (x+1,z)
    p = new double[][]{{x, y, z}, {x + 1, y, z}, {x + 1, y + hB, z}, {x, y + hA, z}};
    uv = new float[][]{{0, 1}, {1, 1}, {1, 1 - hB}, {0, 1 - hA}};
    return quad(out, s, rgb, light, 0f, 0f, -1f, p, uv);
   }
   case SOUTH -> { // z+1 face, corners (x+1,z+1) and (x,z+1)
    p = new double[][]{{x + 1, y, z + 1}, {x, y, z + 1}, {x, y + hB, z + 1}, {x + 1, y + hA, z + 1}};
    uv = new float[][]{{0, 1}, {1, 1}, {1, 1 - hB}, {0, 1 - hA}};
    return quad(out, s, rgb, light, 0f, 0f, 1f, p, uv);
   }
   case WEST -> { // x face, corners (x,z) and (x,z+1)
    p = new double[][]{{x, y, z + 1}, {x, y, z}, {x, y + hA, z}, {x, y + hB, z + 1}};
    uv = new float[][]{{0, 1}, {1, 1}, {1, 1 - hA}, {0, 1 - hB}};
    return quad(out, s, rgb, light, -1f, 0f, 0f, p, uv);
   }
   default -> { // EAST: x+1 face, corners (x+1,z) and (x+1,z+1)
    p = new double[][]{{x + 1, y, z}, {x + 1, y, z + 1}, {x + 1, y + hB, z + 1}, {x + 1, y + hA, z}};
    uv = new float[][]{{0, 1}, {1, 1}, {1, 1 - hB}, {0, 1 - hA}};
    return quad(out, s, rgb, light, 1f, 0f, 0f, p, uv);
   }
  }
 }

 /**
  * Height of the fluid surface at the lattice point (px, py, pz) in [0, 1] above py. The four cells that touch the
  * point are averaged the way vanilla does: full cells count ten times, partial cells once, air counts as empty.
  */
 private static float corner(BlockRenderView world, int px, int py, int pz, Fluid target) {
  float total = 0f;
  int count = 0;
  for (int dx = -1; dx <= 0; dx++) for (int dz = -1; dz <= 0; dz++) {
   BlockPos c = new BlockPos(px + dx, py, pz + dz);
   if (world.getFluidState(c.up()).getFluid().matchesType(target)) return 1f;
   FluidState cs = world.getFluidState(c);
   if (cs.getFluid().matchesType(target)) {
    float h = cs.getHeight(world, c);
    if (h >= 0.8f) { total += h * 10f; count += 10; }
    else { total += h; count++; }
   } else if (!world.getBlockState(c).isSolid()) {
    count++;
   }
  }
  return count == 0 ? 0f : total / count;
 }

 /** True when the neighbour's face toward us is a solid full square, so our face there is hidden. */
 private static boolean covered(BlockRenderView world, BlockPos neighbour, Direction facing) {
  BlockState state = world.getBlockState(neighbour);
  return state.isSideSolidFullSquare(world, neighbour, facing);
 }

 private static Sprite sprite(String name) {
  var atlas = MinecraftClient.getInstance().getBakedModelManager().getAtlas(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE);
  return atlas.getSprite(Identifier.of("minecraft", "block/" + name));
 }

 /**
  * Emits one quad as two triangles. The winding is fixed from the expected normal, so a face is never back-facing
  * whatever order the corners were given in. Returns 1.
  */
 private static int quad(BufferBuilder out, Sprite s, int rgb, int light, float nx, float ny, float nz,
   double[][] p, float[][] uv) {
  // Cross product of the first two edges: if it points against the expected normal, reverse the order.
  double ax = p[1][0] - p[0][0], ay = p[1][1] - p[0][1], az = p[1][2] - p[0][2];
  double bx = p[2][0] - p[0][0], by = p[2][1] - p[0][1], bz = p[2][2] - p[0][2];
  double dot = (ay * bz - az * by) * nx + (az * bx - ax * bz) * ny + (ax * by - ay * bx) * nz;
  int[] order = dot >= 0 ? new int[]{0, 1, 2, 0, 2, 3} : new int[]{0, 2, 1, 0, 3, 2};
  for (int i : order) {
   double[] v = p[i];
   float u = uv[i][0], w = uv[i][1];
   float tu = s.getMinU() + (s.getMaxU() - s.getMinU()) * u;
   float tv = s.getMinV() + (s.getMaxV() - s.getMinV()) * w;
   out.vertex((float) v[0], (float) v[1], (float) v[2])
     .color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, 255)
     .texture(tu, tv)
     .light(light)
     .normal(nx, ny, nz);
  }
  return 1;
 }
}
