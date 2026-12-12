package dev.zexora.engine;
public final class NativeBridge {
 private NativeBridge() {}
 public static native byte[] buildMesh(short[] blocks);
 public static native byte[] buildMeshWithNeighbors(short[] blocks, short[] neighbors);
 public static native byte[] buildShapeMesh(short[] blocks, short[] halo);
 public static native boolean setShapeRegistry(byte[] table);
 public static native int meshIndexCount(short[] blocks);
 public static native int gpuAdapterCount();
 public static native int gpuPipelineProbe();
 public static native byte[] renderSection(short[] blocks, byte[] tiles);
 public static boolean probe() {
  try {
   var file=net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("zexora-native").resolve(System.mapLibraryName("zexora_native"));
   if (!java.nio.file.Files.isRegularFile(file)) return false;
   System.load(file.toAbsolutePath().toString());
   short[] blocks = new short[4096]; blocks[0]=1;
   return meshIndexCount(blocks)==36 && gpuAdapterCount()>0 && gpuPipelineProbe()==1;
  } catch (LinkageError | SecurityException e) { return false; }
 }
}
