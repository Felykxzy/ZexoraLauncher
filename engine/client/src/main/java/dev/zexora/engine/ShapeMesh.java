package dev.zexora.engine;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Output of NativeBridge.buildShapeMesh. The binary layout is defined in engine/src/shapes.rs (to_bytes / from_bytes):
 * little-endian u32 vertex count, u32 index counts for the opaque, cutout and translucent layers,
 * then 44-byte vertices (position x3, normal x3, uv x2 as floats, texture u32, layer u32, tint u32), then all indices.
 */
public final class ShapeMesh {
 public static final int LAYER_OPAQUE = 0, LAYER_CUTOUT = 1, LAYER_TRANSLUCENT = 2, LAYER_COUNT = 3;
 private static final int HEADER = 16, VERTEX = 44;

 private final ByteBuffer data;
 private final int vertexCount;
 private final int[] indexCounts = new int[LAYER_COUNT];
 private final int indexStart;

 private ShapeMesh(ByteBuffer data) {
  this.data = data;
  this.vertexCount = data.getInt(0);
  for (int i = 0; i < LAYER_COUNT; i++) indexCounts[i] = data.getInt(4 + 4 * i);
  this.indexStart = HEADER + vertexCount * VERTEX;
 }

 /** Parses bytes from the native bridge; rejects anything whose size does not match its header. */
 public static ShapeMesh parse(byte[] bytes) {
  if (bytes == null || bytes.length < HEADER) throw new IllegalArgumentException("shape mesh too short");
  ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
  int vertices = buffer.getInt(0);
  long indices = 0;
  for (int i = 0; i < LAYER_COUNT; i++) indices += Integer.toUnsignedLong(buffer.getInt(4 + 4 * i));
  long expected = HEADER + (long) Integer.toUnsignedLong(vertices) * VERTEX + indices * 4;
  if (vertices < 0 || expected != bytes.length) throw new IllegalArgumentException("shape mesh size does not match its header");
  return new ShapeMesh(buffer);
 }

 public int vertexCount() { return vertexCount; }
 public int indexCount(int layer) { return indexCounts[layer]; }

 public float vertexFloat(int vertex, int field) { return data.getFloat(HEADER + vertex * VERTEX + 4 * field); }
 public int vertexTexture(int vertex) { return data.getInt(HEADER + vertex * VERTEX + 32); }
 public int vertexLayer(int vertex) { return data.getInt(HEADER + vertex * VERTEX + 36); }
 public int vertexTint(int vertex) { return data.getInt(HEADER + vertex * VERTEX + 40); }

 /** Index number {@code i} of the given layer, already offset to the start of that layer's indices. */
 public int index(int layer, int i) {
  int before = 0;
  for (int l = 0; l < layer; l++) before += indexCounts[l];
  return data.getInt(indexStart + 4 * (before + i));
 }
}
