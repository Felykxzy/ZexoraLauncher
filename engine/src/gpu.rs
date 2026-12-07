use crate::Mesh;
use wgpu::util::DeviceExt;
pub struct GpuMesh { pub vertices: wgpu::Buffer, pub indices: wgpu::Buffer, pub count: u32 }
impl GpuMesh {
 pub fn upload(device: &wgpu::Device, mesh: &Mesh) -> Option<Self> {
 if mesh.indices.is_empty() || mesh.vertices.is_empty() || mesh.indices.iter().any(|&i| i as usize >= mesh.vertices.len()) {return None;}
 let count=u32::try_from(mesh.indices.len()).ok()?;
 let mut vertices=Vec::new();
 for v in &mesh.vertices {for f in v.position.into_iter().chain(v.normal){vertices.extend(f.to_le_bytes());} vertices.extend(v.material.to_le_bytes());}
 let indices:Vec<u8>=mesh.indices.iter().flat_map(|i|i.to_le_bytes()).collect();
 if vertices.len() as u64 > device.limits().max_buffer_size || indices.len() as u64 > device.limits().max_buffer_size{return None;}
 Some(Self{vertices:device.create_buffer_init(&wgpu::util::BufferInitDescriptor{label:Some("Zexora vertices"),contents:&vertices,usage:wgpu::BufferUsages::VERTEX}),indices:device.create_buffer_init(&wgpu::util::BufferInitDescriptor{label:Some("Zexora indices"),contents:&indices,usage:wgpu::BufferUsages::INDEX}),count})
 }
 pub fn draw(&self,pass:&mut wgpu::RenderPass<'_>){pass.set_vertex_buffer(0,self.vertices.slice(..));pass.set_index_buffer(self.indices.slice(..),wgpu::IndexFormat::Uint32);pass.draw_indexed(0..self.count,0,0..1);}
}
pub const ATTRIBUTES:[wgpu::VertexAttribute;3]=wgpu::vertex_attr_array![0=>Float32x3,1=>Float32x3,2=>Uint32];
pub fn layout()->wgpu::VertexBufferLayout<'static>{wgpu::VertexBufferLayout{array_stride:28,step_mode:wgpu::VertexStepMode::Vertex,attributes:&ATTRIBUTES}}
