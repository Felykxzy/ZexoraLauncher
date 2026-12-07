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
pub extern "system" fn Java_dev_zexora_engine_NativeBridge_uploadSection(env:JNIEnv,_class:JClass,blocks:JShortArray,tiles:jni::objects::JByteArray)->jint {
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
  let target=|format|device.create_texture(&wgpu::TextureDescriptor{label:None,size:wgpu::Extent3d{width:256,height:256,depth_or_array_layers:1},mip_level_count:1,sample_count:1,dimension:wgpu::TextureDimension::D2,format,usage:wgpu::TextureUsages::RENDER_ATTACHMENT,view_formats:&[]});
  let color=target(wgpu::TextureFormat::Rgba8UnormSrgb).create_view(&Default::default());
  let depth=target(wgpu::TextureFormat::Depth32Float).create_view(&Default::default());
  let mut encoder=device.create_command_encoder(&Default::default());
  let gpu=crate::gpu::GpuMesh::upload(&device,&mesh);
  {
   let mut pass=encoder.begin_render_pass(&wgpu::RenderPassDescriptor{label:None,color_attachments:&[Some(wgpu::RenderPassColorAttachment{view:&color,resolve_target:None,ops:wgpu::Operations{load:wgpu::LoadOp::Clear(wgpu::Color::BLACK),store:wgpu::StoreOp::Store}})],depth_stencil_attachment:Some(wgpu::RenderPassDepthStencilAttachment{view:&depth,depth_ops:Some(wgpu::Operations{load:wgpu::LoadOp::Clear(1.),store:wgpu::StoreOp::Store}),stencil_ops:None}),timestamp_writes:None,occlusion_query_set:None});
   pass.set_pipeline(&pipeline.pipeline);
   pass.set_bind_group(0,&bindings,&[]);
   if let Some(ref gpu)=gpu{gpu.draw(&mut pass);}
  }
  queue.submit([encoder.finish()]);
  if pollster::block_on(device.pop_error_scope()).is_some(){return None;}
  i32::try_from(mesh.indices.len()).ok()
 })).ok().flatten().unwrap_or(-1)
}
