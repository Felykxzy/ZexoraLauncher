package dev.zexora.engine;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * Builds the Rust shape registry (see engine/src/shapes.rs, encode format of encode_registry)
 * from the game's baked models.
 *
 * Only opaque, solid-layer full cubes whose six faces are single untinted quads with
 * validated atlas UVs are described. Every other state gets an empty model, which makes the
 * native mesher refuse the section, so that section stays on the vanilla path.
 */
public final class ShapeRegistry {
 /** Cull index order must match FACES in shapes.rs: +X, -X, +Y, -Y, +Z, -Z. */
 private static final Direction[] FACE_ORDER = {
   Direction.EAST, Direction.WEST, Direction.UP, Direction.DOWN, Direction.SOUTH, Direction.NORTH
 };
 private static final int FLAG_FULL_CUBE = 1;
 private static final int FLAG_FULL_OPAQUE = 2;
 private static final int WHITE = 0xFFFF_FFFF;
 private static final int LAYER_OPAQUE = 0;
 private static final int LAYER_CUTOUT = 1;
 /** Cutout blocks (leaves, grass, flowers) and tinted quads are described only when this is set. */
 static final boolean CUTOUT = "1".equals(System.getenv("ZEXORA_SHAPES_CUTOUT"));
 /** 12 corner floats, 8 uv floats, then texture, layer, tint (u32) and cull (i32). */
 private static final int QUAD_BYTES = 12 * 4 + 8 * 4 + 4 * 4;

 public record Built(byte[] table, List<Identifier> textures, BitSet cubeIds, int totalStates) {
  public boolean isCube(int id) { return id > 0 && cubeIds.get(id); }
 }

 private record Entry(int flags, List<byte[]> quads) {
  static final Entry EMPTY = new Entry(0, List.of());
 }

 private static volatile Built current;

 private ShapeRegistry() {}

 /** Builds and installs the registry once. Returns false if it could not be installed. */
 public static synchronized boolean ensureInstalled() {
  if (current != null) return true;
  try {
   long start = System.nanoTime();
   Built built = build();
   boolean ok = NativeBridge.setShapeRegistry(built.table());
   if (!ok) {
    LoggerFactory.getLogger("ZexoraEngine").warn("Zexora Shapes: native registry rejected");
    return false;
   }
   current = built;
   LoggerFactory.getLogger("ZexoraEngine").info(
     "Zexora Shapes: registry installed, cubeStates={} totalStates={} textures={} bytes={} ms={}",
     built.cubeIds().cardinality(), built.totalStates(), built.textures().size(), built.table().length,
     (System.nanoTime() - start) / 1_000_000);
   return true;
  } catch (Throwable t) {
   LoggerFactory.getLogger("ZexoraEngine").warn("Zexora Shapes: registry build failed, vanilla only", t);
   return false;
  }
 }

 /** Forgets the installed registry; the next ensureInstalled() rebuilds it from the new models. */
 public static synchronized void reset() {
  current = null;
 }

 /** The last installed registry, or null. */
 public static Built installed() {
  return current;
 }

 /** Builds the registry table without installing it. */
 public static Built build() {
  var renderer = MinecraftClient.getInstance().getBlockRenderManager();
  var textures = new ArrayList<Identifier>();
  int size = Block.STATE_IDS.size();
  var encoded = new ArrayList<Entry>(size);
  var cubeIds = new BitSet(size);
  for (int id = 0; id < size; id++) {
   BlockState state = Block.STATE_IDS.get(id);
   Entry entry = Entry.EMPTY;
   if (state != null && !state.isAir()) {
    if (Block.getRawIdFromState(state) != id) {
     throw new IllegalStateException("state id mismatch at " + id);
    }
    entry = describe(state, renderer.getModel(state), textures);
   }
   if ((entry.flags() & FLAG_FULL_CUBE) != 0) cubeIds.set(id);
   encoded.add(entry);
  }

  int total = 4;
  for (Entry e : encoded) total += 1 + 4 + e.quads().size() * QUAD_BYTES;
  ByteBuffer out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
  out.putInt(encoded.size());
  for (Entry e : encoded) {
   out.put((byte) e.flags());
   out.putInt(e.quads().size());
   for (byte[] q : e.quads()) out.put(q);
  }
  return new Built(out.array(), List.copyOf(textures), cubeIds, size);
 }

 private static Entry describe(BlockState state, BakedModel model, List<Identifier> textures) {
  // Solid is always described. Cutout is described only with ZEXORA_SHAPES_CUTOUT; translucent and water never are.
  var renderLayer = RenderLayers.getBlockLayer(state);
  int layer;
  if (renderLayer == RenderLayer.getSolid()) {
   layer = LAYER_OPAQUE;
  } else if (CUTOUT && (renderLayer == RenderLayer.getCutout() || renderLayer == RenderLayer.getCutoutMipped())) {
   layer = LAYER_CUTOUT;
  } else {
   return Entry.EMPTY;
  }
  if (!model.getQuads(state, null, Random.create()).isEmpty()) return Entry.EMPTY;

  var quads = new ArrayList<byte[]>(6);
  for (int face = 0; face < 6; face++) {
   Direction dir = FACE_ORDER[face];
   List<BakedQuad> faceQuads = seedStable(state, model, dir);
   if (faceQuads == null || faceQuads.size() != 1) return Entry.EMPTY;
   BakedQuad quad = faceQuads.get(0);
   if (quad.hasTint() && !CUTOUT) return Entry.EMPTY;
   var sprite = quad.getSprite();
   int[] data = quad.getVertexData();
   if (!CubeFaceValidation.valid(data, dir.getAxis().ordinal(),
     dir.getDirection() == Direction.AxisDirection.POSITIVE,
     sprite.getMinU(), sprite.getMaxU(), sprite.getMinV(), sprite.getMaxV())) {
    return Entry.EMPTY;
   }
   int texture = indexOf(textures, sprite.getContents().getId());
   // Tint word: raw state id in the high 16 bits, tint index + 1 in the low 8 bits; WHITE means no tint.
   // Only tint index 0 is used for now (leaves and grass). Blocks with a second tint layer need the real index.
   int tint = quad.hasTint()
     ? ((Block.getRawIdFromState(state) & 0xFFFF) << 8) | 1
     : WHITE;
   quads.add(encodeQuad(data, dir, face, texture, layer, tint));
  }

  int flags = FLAG_FULL_CUBE | (state.isOpaqueFullCube() ? FLAG_FULL_OPAQUE : 0);
  return new Entry(flags, quads);
 }

 /** Returns the face quads only if two different random seeds give the same single quad sprite. */
 private static List<BakedQuad> seedStable(BlockState state, BakedModel model, Direction dir) {
  var random = Random.create();
  random.setSeed(state.getRenderingSeed(BlockPos.ORIGIN));
  List<BakedQuad> first = model.getQuads(state, dir, random);
  random.setSeed(state.getRenderingSeed(BlockPos.ORIGIN.add(1, 0, 1)));
  List<BakedQuad> second = model.getQuads(state, dir, random);
  if (first.size() != second.size()) return null;
  for (int i = 0; i < first.size(); i++) {
   if (!first.get(i).getSprite().getContents().getId().equals(second.get(i).getSprite().getContents().getId())) {
    return null;
   }
  }
  return first;
 }

 private static int indexOf(List<Identifier> textures, Identifier id) {
  int at = textures.indexOf(id);
  if (at >= 0) return at;
  textures.add(id);
  return textures.size() - 1;
 }

 /**
  * Encodes one quad as floats in the Rust order: 4 corners xyz, 4 corners uv, texture, layer, tint, cull.
  * The corner order is flipped when needed so that the triangles wind against the face normal,
  * as shapes.rs requires.
  */
 private static byte[] encodeQuad(int[] data, Direction dir, int cullIndex, int texture, int layer, int tint) {
  float[][] p = new float[4][3];
  float[][] uv = new float[4][2];
  for (int i = 0; i < 4; i++) {
   int o = i * 8;
   p[i][0] = Float.intBitsToFloat(data[o]);
   p[i][1] = Float.intBitsToFloat(data[o + 1]);
   p[i][2] = Float.intBitsToFloat(data[o + 2]);
   uv[i][0] = Float.intBitsToFloat(data[o + 4]);
   uv[i][1] = Float.intBitsToFloat(data[o + 5]);
  }
  int[] order = {0, 1, 2, 3};
  if (dot(cross(sub(p[1], p[0]), sub(p[2], p[0])), dir) < 0) {
   order = new int[]{0, 3, 2, 1};
  }
  ByteBuffer out = ByteBuffer.allocate(QUAD_BYTES).order(ByteOrder.LITTLE_ENDIAN);
  for (int i : order) for (int d = 0; d < 3; d++) out.putFloat(p[i][d]);
  for (int i : order) for (int d = 0; d < 2; d++) out.putFloat(uv[i][d]);
  out.putInt(texture);
  out.putInt(layer);
  out.putInt(tint);
  out.putInt(cullIndex);
  return out.array();
 }

 private static float[] sub(float[] a, float[] b) {
  return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
 }

 private static float[] cross(float[] a, float[] b) {
  return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
 }

 private static float dot(float[] n, Direction dir) {
  return n[0] * dir.getOffsetX() + n[1] * dir.getOffsetY() + n[2] * dir.getOffsetZ();
 }

 public static void test() {
  Built built = build();
  if (built.table().length < 4) throw new IllegalStateException("Shape registry is empty");
  ByteBuffer in = ByteBuffer.wrap(built.table()).order(ByteOrder.LITTLE_ENDIAN);
  if (in.getInt() != built.totalStates()) throw new IllegalStateException("Shape registry count mismatch");
  LoggerFactory.getLogger("ZexoraEngine").info("Zexora Shapes: registry encode check OK");
 }
}
