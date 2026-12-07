use crate::gpu;
pub struct TerrainPipeline { pub pipeline: wgpu::RenderPipeline, pub bindings: wgpu::BindGroupLayout }
impl TerrainPipeline {
 pub fn new(device:&wgpu::Device, format:wgpu::TextureFormat)->Self {
 let shader=device.create_shader_module(wgpu::ShaderModuleDescriptor{label:Some("Zexora terrain"),source:wgpu::ShaderSource::Wgsl(include_str!("terrain.wgsl").into())});
 let bindings=device.create_bind_group_layout(&wgpu::BindGroupLayoutDescriptor{label:Some("Terrain bindings"),entries:&[
 wgpu::BindGroupLayoutEntry{binding:0,visibility:wgpu::ShaderStages::VERTEX_FRAGMENT,ty:wgpu::BindingType::Buffer{ty:wgpu::BufferBindingType::Uniform,has_dynamic_offset:false,min_binding_size:wgpu::BufferSize::new(96)},count:None},
 wgpu::BindGroupLayoutEntry{binding:1,visibility:wgpu::ShaderStages::FRAGMENT,ty:wgpu::BindingType::Texture{sample_type:wgpu::TextureSampleType::Float{filterable:true},view_dimension:wgpu::TextureViewDimension::D2Array,multisampled:false},count:None},
 wgpu::BindGroupLayoutEntry{binding:2,visibility:wgpu::ShaderStages::FRAGMENT,ty:wgpu::BindingType::Sampler(wgpu::SamplerBindingType::Filtering),count:None}]});
 let layout=device.create_pipeline_layout(&wgpu::PipelineLayoutDescriptor{label:None,bind_group_layouts:&[&bindings],push_constant_ranges:&[]});
 let pipeline=device.create_render_pipeline(&wgpu::RenderPipelineDescriptor{
 label:Some("Terrain pipeline"),layout:Some(&layout),
 vertex:wgpu::VertexState{module:&shader,entry_point:Some("vs_main"),compilation_options:Default::default(),buffers:&[gpu::layout()]},
 fragment:Some(wgpu::FragmentState{module:&shader,entry_point:Some("fs_main"),compilation_options:Default::default(),targets:&[Some(wgpu::ColorTargetState{format,blend:None,write_mask:wgpu::ColorWrites::ALL})]}),
 primitive:wgpu::PrimitiveState{cull_mode:Some(wgpu::Face::Back),..Default::default()},
 depth_stencil:Some(wgpu::DepthStencilState{format:wgpu::TextureFormat::Depth32Float,depth_write_enabled:true,depth_compare:wgpu::CompareFunction::Less,stencil:Default::default(),bias:Default::default()}),
 multisample:Default::default(),multiview:None,cache:None});
 Self{pipeline,bindings}
 }
 pub fn bind(&self,device:&wgpu::Device,uniform:&wgpu::Buffer,view:&wgpu::TextureView,sampler:&wgpu::Sampler)->wgpu::BindGroup{
 device.create_bind_group(&wgpu::BindGroupDescriptor{label:None,layout:&self.bindings,entries:&[
 wgpu::BindGroupEntry{binding:0,resource:uniform.as_entire_binding()},
 wgpu::BindGroupEntry{binding:1,resource:wgpu::BindingResource::TextureView(view)},
 wgpu::BindGroupEntry{binding:2,resource:wgpu::BindingResource::Sampler(sampler)}]})
 }
}
pub fn upload_tiles(device:&wgpu::Device,queue:&wgpu::Queue,size:u32,layers:u32,rgba:&[u8])->Option<(wgpu::Texture,wgpu::TextureView,wgpu::Sampler)>{
 let limits=device.limits();
 if size==0||layers==0||size>limits.max_texture_dimension_2d||layers>limits.max_texture_array_layers{return None;}
 let row=size.checked_mul(4)?;
 let bytes=(row as usize).checked_mul(size as usize)?.checked_mul(layers as usize)?;
 if rgba.len()!=bytes{return None;}
 let extent=wgpu::Extent3d{width:size,height:size,depth_or_array_layers:layers};
 let texture=device.create_texture(&wgpu::TextureDescriptor{label:Some("Terrain tiles"),size:extent,mip_level_count:1,sample_count:1,dimension:wgpu::TextureDimension::D2,format:wgpu::TextureFormat::Rgba8UnormSrgb,usage:wgpu::TextureUsages::TEXTURE_BINDING|wgpu::TextureUsages::COPY_DST,view_formats:&[]});
 queue.write_texture(wgpu::TexelCopyTextureInfo{texture:&texture,mip_level:0,origin:wgpu::Origin3d::ZERO,aspect:wgpu::TextureAspect::All},rgba,wgpu::TexelCopyBufferLayout{offset:0,bytes_per_row:Some(row),rows_per_image:Some(size)},extent);
 let view=texture.create_view(&wgpu::TextureViewDescriptor{dimension:Some(wgpu::TextureViewDimension::D2Array),..Default::default()});
 let sampler=device.create_sampler(&wgpu::SamplerDescriptor{address_mode_u:wgpu::AddressMode::Repeat,address_mode_v:wgpu::AddressMode::Repeat,..Default::default()});
 Some((texture,view,sampler))
}
pub fn scene_bytes(matrix:[f32;16],origin:[f32;4],light:[f32;4])->[u8;96]{
 let mut bytes=[0;96];
 for (i,v) in matrix.into_iter().chain(origin).chain(light).enumerate(){bytes[i*4..i*4+4].copy_from_slice(&v.to_le_bytes());}
 bytes
}
#[cfg(test)] mod tests { #[test] fn uniform_layout(){let b=super::scene_bytes([1.;16],[2.;4],[3.;4]);assert_eq!(&b[64..68],&2f32.to_le_bytes());assert_eq!(&b[80..84],&3f32.to_le_bytes());} }
