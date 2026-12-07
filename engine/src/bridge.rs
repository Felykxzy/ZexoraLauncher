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
