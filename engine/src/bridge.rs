use jni::{JNIEnv,objects::{JClass,JShortArray},sys::jint};
#[no_mangle]
pub extern "system" fn Java_dev_zexora_engine_NativeBridge_meshIndexCount(env:JNIEnv,_class:JClass,blocks:JShortArray)->jint {
 std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
 if env.get_array_length(&blocks).ok()? as usize != crate::VOLUME{return None;}
 let mut data=[0i16;crate::VOLUME];
 env.get_short_array_region(&blocks,0,&mut data).ok()?;
 let voxels=data.map(|v|v as u16);
 i32::try_from(crate::greedy_mesh(&voxels).ok()?.indices.len()).ok()
 })).ok().flatten().unwrap_or(-1)
}

#[no_mangle]
pub extern "system" fn Java_dev_zexora_engine_NativeBridge_gpuAdapterCount(_env:JNIEnv,_class:JClass)->jint {
 std::panic::catch_unwind(|| i32::try_from(wgpu::Instance::default().enumerate_adapters(wgpu::Backends::all()).len()).unwrap_or(-1)).unwrap_or(-1)
}

#[no_mangle]
pub extern "system" fn Java_dev_zexora_engine_NativeBridge_gpuPipelineProbe(_env:JNIEnv,_class:JClass)->jint {
 std::panic::catch_unwind(|| {
  let instance=wgpu::Instance::default();
  let Some(adapter)=instance.enumerate_adapters(wgpu::Backends::all()).into_iter().next() else{return -1;};
  let Ok((device,_queue))=pollster::block_on(adapter.request_device(&wgpu::DeviceDescriptor::default(),None)) else{return -2;};
  device.push_error_scope(wgpu::ErrorFilter::Validation);
  let _pipeline=crate::pipeline::TerrainPipeline::new(&device,wgpu::TextureFormat::Rgba8UnormSrgb);
  if pollster::block_on(device.pop_error_scope()).is_some(){return -3;}
  1
 }).unwrap_or(-4)
}

#[no_mangle]
pub extern "system" fn Java_dev_zexora_engine_NativeBridge_renderSection(env:JNIEnv,_class:JClass,blocks:JShortArray,tiles:jni::objects::JByteArray)->jni::sys::jbyteArray {
 std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
  if env.get_array_length(&blocks).ok()? as usize != crate::VOLUME || env.get_array_length(&tiles).ok()? != 2048{return None;}
  let mut data=[0i16;crate::VOLUME];
  env.get_short_array_region(&blocks,0,&mut data).ok()?;
  if data.iter().any(|&v| !(0..=2).contains(&v)){return None;}
  let rgba=env.convert_byte_array(&tiles).ok()?;
  let mesh=crate::greedy_mesh(&data.map(|v|v as u16)).ok()?;
  let instance=wgpu::Instance::default();
  let adapter=instance.enumerate_adapters(wgpu::Backends::all()).into_iter().next()?;
  let (device,queue)=pollster::block_on(adapter.request_device(&wgpu::DeviceDescriptor::default(),None)).ok()?;
  device.push_error_scope(wgpu::ErrorFilter::Validation);
  let (_texture,view,sampler)=crate::pipeline::upload_tiles(&device,&queue,16,2,&rgba)?;
  let pipeline=crate::pipeline::TerrainPipeline::new(&device,wgpu::TextureFormat::Rgba8UnormSrgb);
  use wgpu::util::DeviceExt;
  let matrix=[0.08,0.03,0.02,0., 0.,0.08,-0.02,0., -0.08,0.03,0.02,0., 0.,-0.9,0.4,1.];
  let uniform=device.create_buffer_init(&wgpu::util::BufferInitDescriptor{label:None,contents:&crate::pipeline::scene_bytes(matrix,[0.;4],[0.3,0.8,0.3,0.4]),usage:wgpu::BufferUsages::UNIFORM});
  let bindings=pipeline.bind(&device,&uniform,&view,&sampler);
  let target=|format|device.create_texture(&wgpu::TextureDescriptor{label:None,size:wgpu::Extent3d{width:256,height:256,depth_or_array_layers:1},mip_level_count:1,sample_count:1,dimension:wgpu::TextureDimension::D2,format,usage:wgpu::TextureUsages::RENDER_ATTACHMENT | if format==wgpu::TextureFormat::Rgba8UnormSrgb {wgpu::TextureUsages::COPY_SRC} else {wgpu::TextureUsages::empty()},view_formats:&[]});
  let color_texture=target(wgpu::TextureFormat::Rgba8UnormSrgb);
  let color=color_texture.create_view(&Default::default());
  let depth=target(wgpu::TextureFormat::Depth32Float).create_view(&Default::default());
  let mut encoder=device.create_command_encoder(&Default::default());
  let gpu=crate::gpu::GpuMesh::upload(&device,&mesh);
  {
   let mut pass=encoder.begin_render_pass(&wgpu::RenderPassDescriptor{label:None,color_attachments:&[Some(wgpu::RenderPassColorAttachment{view:&color,resolve_target:None,ops:wgpu::Operations{load:wgpu::LoadOp::Clear(wgpu::Color::BLACK),store:wgpu::StoreOp::Store}})],depth_stencil_attachment:Some(wgpu::RenderPassDepthStencilAttachment{view:&depth,depth_ops:Some(wgpu::Operations{load:wgpu::LoadOp::Clear(1.),store:wgpu::StoreOp::Store}),stencil_ops:None}),timestamp_writes:None,occlusion_query_set:None});
   pass.set_pipeline(&pipeline.pipeline);
   pass.set_bind_group(0,&bindings,&[]);
   if let Some(ref gpu)=gpu{gpu.draw(&mut pass);}
  }
  let readback=device.create_buffer(&wgpu::BufferDescriptor{label:Some("Section readback"),size:262144,usage:wgpu::BufferUsages::COPY_DST|wgpu::BufferUsages::MAP_READ,mapped_at_creation:false});
  encoder.copy_texture_to_buffer(wgpu::TexelCopyTextureInfo{texture:&color_texture,mip_level:0,origin:wgpu::Origin3d::ZERO,aspect:wgpu::TextureAspect::All},wgpu::TexelCopyBufferInfo{buffer:&readback,layout:wgpu::TexelCopyBufferLayout{offset:0,bytes_per_row:Some(1024),rows_per_image:Some(256)}},wgpu::Extent3d{width:256,height:256,depth_or_array_layers:1});
  queue.submit([encoder.finish()]);
  if pollster::block_on(device.pop_error_scope()).is_some(){return None;}
  let slice=readback.slice(..);
  let (tx,rx)=std::sync::mpsc::channel();
  slice.map_async(wgpu::MapMode::Read,move |r|{let _=tx.send(r);});
  let _=device.poll(wgpu::Maintain::Wait);
  rx.recv().ok()?.ok()?;
  let pixels=slice.get_mapped_range().to_vec();
  readback.unmap();
  env.byte_array_from_slice(&pixels).ok().map(|a|a.into_raw())
 })).ok().flatten().unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_dev_zexora_engine_NativeBridge_buildMesh(env:JNIEnv,_class:JClass,blocks:JShortArray)->jni::sys::jbyteArray {
 std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
  if env.get_array_length(&blocks).ok()? as usize != crate::VOLUME{return None;}
  let mut data=[0i16;crate::VOLUME];
  env.get_short_array_region(&blocks,0,&mut data).ok()?;
  let mesh=crate::greedy_mesh(&data.map(|v|v as u16)).ok()?;
  let mut bytes=Vec::with_capacity(8+mesh.vertices.len()*28+mesh.indices.len()*4);
  bytes.extend(u32::try_from(mesh.vertices.len()).ok()?.to_le_bytes());
  bytes.extend(u32::try_from(mesh.indices.len()).ok()?.to_le_bytes());
  for v in mesh.vertices {
   for f in v.position.into_iter().chain(v.normal){bytes.extend(f.to_le_bytes());}
   bytes.extend(v.material.to_le_bytes());
  }
  for i in mesh.indices {bytes.extend(i.to_le_bytes());}
  env.byte_array_from_slice(&bytes).ok().map(|a|a.into_raw())
 })).ok().flatten().unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_dev_zexora_engine_NativeBridge_buildMeshWithNeighbors(env:JNIEnv,_class:JClass,blocks:JShortArray,neighbors:JShortArray)->jni::sys::jbyteArray {
 std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
  if env.get_array_length(&blocks).ok()? as usize != crate::VOLUME{return None;}
  let mut data=[0i16;crate::VOLUME];
  env.get_short_array_region(&blocks,0,&mut data).ok()?;
  let mut halo=[0i16;6*crate::SIDE*crate::SIDE];
  if env.get_array_length(&neighbors).ok()? as usize != halo.len(){return None;}
  env.get_short_array_region(&neighbors,0,&mut halo).ok()?;
  let mesh=crate::greedy::greedy_mesh_with_neighbors(&data.map(|v|v as u16),&halo.map(|v|v as u16)).ok()?;
  let mut bytes=Vec::with_capacity(8+mesh.vertices.len()*28+mesh.indices.len()*4);
  bytes.extend(u32::try_from(mesh.vertices.len()).ok()?.to_le_bytes());
  bytes.extend(u32::try_from(mesh.indices.len()).ok()?.to_le_bytes());
  for v in mesh.vertices {
   for f in v.position.into_iter().chain(v.normal){bytes.extend(f.to_le_bytes());}
   bytes.extend(v.material.to_le_bytes());
  }
  for i in mesh.indices {bytes.extend(i.to_le_bytes());}
  env.byte_array_from_slice(&bytes).ok().map(|a|a.into_raw())
 })).ok().flatten().unwrap_or(std::ptr::null_mut())
}

/// Block models for the shape mesher, installed once by Java (see shapes.rs for the table format).
/// Until one is installed, buildShapeMesh returns null and Java keeps the vanilla path.
static SHAPE_REGISTRY: std::sync::RwLock<Option<crate::shapes::Registry>> = std::sync::RwLock::new(None);

#[no_mangle]
pub extern "system" fn Java_dev_zexora_engine_NativeBridge_setShapeRegistry(env:JNIEnv,_class:JClass,table:jni::objects::JByteArray)->jni::sys::jboolean {
 std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
  let bytes=env.convert_byte_array(&table).ok()?;
  let registry=crate::shapes::parse_registry(&bytes).ok()?;
  *SHAPE_REGISTRY.write().ok()?=Some(registry);
  Some(1)
 })).ok().flatten().unwrap_or(0)
}

/// Shape-aware mesh (see shapes.rs). Blocks hold block state ids, halo the six neighbour planes.
#[no_mangle]
pub extern "system" fn Java_dev_zexora_engine_NativeBridge_buildShapeMesh(env:JNIEnv,_class:JClass,blocks:JShortArray,halo:JShortArray)->jni::sys::jbyteArray {
 std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
  if env.get_array_length(&blocks).ok()? as usize != crate::VOLUME{return None;}
  let mut data=[0i16;crate::VOLUME];
  env.get_short_array_region(&blocks,0,&mut data).ok()?;
  let planes=6*crate::SIDE*crate::SIDE;
  if env.get_array_length(&halo).ok()? as usize != planes{return None;}
  let mut neighbors=vec![0i16;planes];
  env.get_short_array_region(&halo,0,&mut neighbors).ok()?;
  let guard=SHAPE_REGISTRY.read().ok()?;
  let registry=guard.as_ref()?;
  let blocks16:Vec<u16>=data.iter().map(|&v|v as u16).collect();
  let halo16:Vec<u16>=neighbors.iter().map(|&v|v as u16).collect();
  let mesh=crate::shapes::mesh_shapes(&blocks16,&halo16,registry).ok()?;
  env.byte_array_from_slice(&crate::shapes::to_bytes(&mesh)).ok().map(|a|a.into_raw())
 })).ok().flatten().unwrap_or(std::ptr::null_mut())
}
