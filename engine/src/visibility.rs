use crate::{Mesh,Vertex};
use std::collections::HashMap;
#[derive(Clone,Copy,Debug,PartialEq,Eq,Hash)]
pub struct ChunkId(pub i32,pub i32,pub i32);
pub struct MeshBudget { limit: usize, used: usize, entries: HashMap<ChunkId,usize> }
impl MeshBudget {
 pub fn new(limit:usize)->Self { Self{limit,used:0,entries:HashMap::new()} }
 pub fn used(&self)->usize { self.used }
 pub fn reserve(&mut self,id:ChunkId,mesh:&Mesh)->bool {
 let Some(bytes)=mesh.vertices.len().checked_mul(std::mem::size_of::<Vertex>()).and_then(|v|mesh.indices.len().checked_mul(4).and_then(|i|v.checked_add(i))) else{return false};
 let old=self.entries.get(&id).copied().unwrap_or(0);
 let Some(next)=(self.used-old).checked_add(bytes) else{return false};
 if next>self.limit{return false;} self.entries.insert(id,bytes);self.used=next;true
 }
 pub fn release(&mut self,id:ChunkId){if let Some(n)=self.entries.remove(&id){self.used-=n;}}
}
/// Planes point inward; invalid inputs conservatively remain visible.
pub fn visible(planes:&[[f32;4];6],min:[f32;3],max:[f32;3])->bool {
 if min.iter().chain(max.iter()).any(|x|!x.is_finite()) || (0..3).any(|i|min[i]>max[i]) {return true;}
 !planes.iter().any(|p| {
 if p.iter().any(|x|!x.is_finite()){return false;}
 let distance=p[3]+(0..3).map(|i|p[i]*if p[i]>=0.0{max[i]}else{min[i]}).sum::<f32>();
 distance<0.0
 })
}
#[cfg(test)]
mod tests {
 use super::*;
 #[test] fn budget(){let m=crate::greedy_mesh(&[1;crate::VOLUME]).unwrap();let mut b=MeshBudget::new(1000);let id=ChunkId(0,0,0);assert!(b.reserve(id,&m));let n=b.used();assert!(b.reserve(id,&m));assert_eq!(b.used(),n);assert!(!b.reserve(ChunkId(1,0,0),&m));b.release(id);assert_eq!(b.used(),0);}
 #[test] fn culling(){let mut p=[[0.;4];6];p[0]=[1.,0.,0.,0.];assert!(!visible(&p,[-3.,0.,0.],[-1.,1.,1.]));assert!(visible(&p,[-1.,0.,0.],[1.,1.,1.]));}
}
