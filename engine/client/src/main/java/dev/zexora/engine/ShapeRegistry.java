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
 * Solid, cutout and (with ZEXORA_SHAPES_TRANSLUCENT) translucent block models are described quad by quad.
 * Full cubes also get the cube flag, which lets neighbours hide their shared faces. States without any quads
 * (fluids, block entities) are not described, so a section containing one stays on the vanilla path.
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
 private static final int LAYER_TRANSLUCENT = 2;
 /** Cutout blocks (leaves, grass, flowers) and tinted quads are described only when this is set. */
 static final boolean CUTOUT = "1".equals(System.getenv("ZEXORA_SHAPES_CUTOUT"));
 /** Partial models (stairs, slabs) in the opaque layer. Off by default, see describe(). */
 // ZEXORA_SHAPES_PARTIAL: "1" = both layers, "opaque" = partial solid models only, "cutout" = partial cutout models only.
 static final String PARTIAL_MODE = System.getenv("ZEXORA_SHAPES_PARTIAL") == null ? "" : System.getenv("ZEXORA_SHAPES_PARTIAL");
 static final boolean PARTIAL_OPAQUE = PARTIAL_MODE.equals("1") || PARTIAL_MODE.equals("opaque");
 static final boolean PARTIAL_CUTOUT = PARTIAL_MODE.equals("1") || PARTIAL_MODE.equals("cutout");
 // Diagnosis only: partial quads keep the order from the model instead of being flipped by their face direction.
 static final boolean KEEP_WINDING = "keep".equals(System.getenv("ZEXORA_SHAPES_WINDING"));
 /** Translucent blocks (glass) are described only when this is set. Fluids are never described. */
 static final boolean TRANSLUCENT = "1".equals(System.getenv("ZEXORA_SHAPES_TRANSLUCENT"));
 /** 12 corner floats, 8 uv floats, then texture, layer, tint (u32) and cull (i32). */
 private static final int QUAD_BYTES = 12 * 4 + 8 * 4 + 4 * 4;

 public record Built(byte[] table, List<Identifier> textures, BitSet cubeIds, BitSet drawableIds, int totalStates) {
  public boolean isCube(int id) { return id > 0 && cubeIds.get(id); }
  /** True when the state has at least one described quad, so the native mesher can draw it. */
  public boolean isDrawable(int id) { return id > 0 && drawableIds.get(id); }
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
  var drawableIds = new BitSet(size);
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
   if (!entry.quads().isEmpty()) drawableIds.set(id);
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
  if (System.getenv("ZEXORA_AUTOTEST") != null) {
   // Which block types the registry treats as full culling cubes. Partial blocks must not appear here.
   var names = new java.util.TreeSet<String>();
   for (int id = cubeIds.nextSetBit(0); id >= 0; id = cubeIds.nextSetBit(id + 1)) {
    names.add(net.minecraft.registry.Registries.BLOCK.getId(Block.STATE_IDS.get(id).getBlock()).toString());
   }
   LoggerFactory.getLogger("ZexoraEngine").info("Zexora Shapes: full cube blocks = {}", String.join(" ", names));
  }
  return new Built(out.array(), List.copyOf(textures), cubeIds, drawableIds, size);
 }

 private static final boolean SNOW_LOG = "1".equals(System.getenv("ZEXORA_SNOW_LOG"));

 private static Entry describe(BlockState state, BakedModel model, List<Identifier> textures) {
  var renderLayer = RenderLayers.getBlockLayer(state);
  if (SNOW_LOG && state.getBlock() instanceof net.minecraft.block.SnowBlock) {
   // Diagnosis: which render layer snow gets, and how many quads its model gives (no culling, and per face).
   int unculled = quadsFor(state, model, null).size();
   int[] perFace = new int[6];
   for (int face = 0; face < 6; face++) perFace[face] = quadsFor(state, model, FACE_ORDER[face]).size();
   org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora Snow: state={} renderLayer={} unculled={} perFace={} cube={}",
     state, renderLayer, unculled, java.util.Arrays.toString(perFace), describeCube(state, model, textures, LAYER_OPAQUE) != null);
  }
  int layer;
  if (renderLayer == RenderLayer.getSolid()) {
   layer = LAYER_OPAQUE;
  } else if (CUTOUT && (renderLayer == RenderLayer.getCutout() || renderLayer == RenderLayer.getCutoutMipped())) {
   layer = LAYER_CUTOUT;
  } else if (TRANSLUCENT && renderLayer == RenderLayer.getTranslucent()) {
   layer = LAYER_TRANSLUCENT;
  } else {
   return Entry.EMPTY;
  }
  Entry cube = describeCube(state, model, textures, layer);
  if (cube != null) return cube;
  // Partial models (stairs, slabs, snow layers) are off by default: with them on, the comparison got much worse
  // (cutout row MAE 0.117 and up). Enable with ZEXORA_SHAPES_PARTIAL=1 only to debug.
  // Cutout partial models (cross plants) are allowed only with PARTIAL as well, so they can be tested alone.
  return (layer == LAYER_OPAQUE && PARTIAL_OPAQUE) || (layer == LAYER_CUTOUT && CUTOUT && PARTIAL_CUTOUT)
   ? describeGeneral(state, model, textures, layer) : Entry.EMPTY;
 }

 /** A full block with exactly one quad per face. Only these mark the block as a culling cube. Null if not one. */
 private static Entry describeCube(BlockState state, BakedModel model, List<Identifier> textures, int layer) {
  // Snow layers are never culling cubes. At height 8 the model is a full box, and treating it as a cube made the
  // native render lose faces (autotest: 42 % holes as a cube, 0.03-0.9 % as a general model, rows 11 and 12).
  if (state.getBlock() instanceof net.minecraft.block.SnowBlock) return null;
  if (!model.getQuads(state, null, Random.create()).isEmpty()) return null;
  var quads = new ArrayList<byte[]>(6);
  for (int face = 0; face < 6; face++) {
   Direction dir = FACE_ORDER[face];
   // One quad per face, or a base plus a tinted overlay (grass block sides). Each must cover the whole face.
   List<BakedQuad> faceQuads = seedStable(state, model, dir);
   if (faceQuads == null || faceQuads.isEmpty() || faceQuads.size() > 2) return null;
   for (BakedQuad quad : faceQuads) {
    if (quad.hasTint() && !CUTOUT) return null;
    var sprite = quad.getSprite();
    if (!CubeFaceValidation.valid(quad.getVertexData(), dir.getAxis().ordinal(),
      dir.getDirection() == Direction.AxisDirection.POSITIVE,
      sprite.getMinU(), sprite.getMaxU(), sprite.getMinV(), sprite.getMaxV())) {
     return null;
    }
    quads.add(encodeQuad(quad.getVertexData(), dir, face,
      indexOf(textures, sprite.getContents().getId()), layer, tintWord(state, quad), true));
   }
  }
  int flags = FLAG_FULL_CUBE | (state.isOpaqueFullCube() ? FLAG_FULL_OPAQUE : 0);
  return new Entry(flags, quads);
 }

 /**
  * Any other model (stairs, slabs, fences, cross plants, glass panes...): every quad is kept. A quad from a face
  * list is culled by the neighbour on that face; the rest are never culled. Such a block is not a culling cube.
  */
 private static Entry describeGeneral(BlockState state, BakedModel model, List<Identifier> textures, int layer) {
  var quads = new ArrayList<byte[]>();
  for (BakedQuad quad : quadsFor(state, model, null)) {
   if (!addGeneralQuad(quads, state, quad, textures, layer, -1)) return Entry.EMPTY;
  }
  for (int face = 0; face < 6; face++) {
   for (BakedQuad quad : quadsFor(state, model, FACE_ORDER[face])) {
    if (!addGeneralQuad(quads, state, quad, textures, layer, face)) return Entry.EMPTY;
   }
  }
  return quads.isEmpty() ? Entry.EMPTY : new Entry(0, quads);
 }

 private static boolean addGeneralQuad(List<byte[]> quads, BlockState state, BakedQuad quad,
   List<Identifier> textures, int layer, int cull) {
  if (quad.hasTint() && (layer == LAYER_OPAQUE || !CUTOUT)) return false; // tints only in cutout
  var sprite = quad.getSprite();
  // The winding follows the quad's own face direction, as encodeQuad expects.
  quads.add(encodeQuad(quad.getVertexData(), quad.getFace(), cull,
    indexOf(textures, sprite.getContents().getId()), layer, tintWord(state, quad), !KEEP_WINDING));
  return true;
 }

 private static List<BakedQuad> quadsFor(BlockState state, BakedModel model, Direction dir) {
  var random = Random.create();
  random.setSeed(state.getRenderingSeed(BlockPos.ORIGIN));
  return model.getQuads(state, dir, random);
 }

 /** Tint word: raw state id in the high 16 bits, tint index + 1 in the low 8 bits; WHITE means no tint. */
 private static int tintWord(BlockState state, BakedQuad quad) {
  // Only tint index 0 is used for now (leaves, grass). Blocks with a second tint layer need the real index.
  return quad.hasTint() ? ((Block.getRawIdFromState(state) & 0xFFFF) << 8) | 1 : WHITE;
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
 private static byte[] encodeQuad(int[] data, Direction dir, int cullIndex, int texture, int layer, int tint, boolean flipByDir) {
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
  // Newell normal over all four corners: the first triangle alone can be degenerate, which flips the wrong half.
  float[] normal = new float[3];
  for (int i = 0; i < 4; i++) {
   float[] a = p[i], b = p[(i + 1) % 4];
   normal[0] += (a[1] - b[1]) * (a[2] + b[2]);
   normal[1] += (a[2] - b[2]) * (a[0] + b[0]);
   normal[2] += (a[0] - b[0]) * (a[1] + b[1]);
  }
  if (flipByDir && dot(normal, dir) < 0) {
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
