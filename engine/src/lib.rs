mod bridge;
pub mod pipeline;
pub mod gpu;
pub mod visibility;
pub mod parallel;
pub use parallel::{mesh_batch, recommended_workers};
pub mod greedy;
pub mod shapes;
pub use greedy::greedy_mesh;
pub const SIDE: usize = 16;
pub const VOLUME: usize = SIDE * SIDE * SIDE;
#[repr(C)]
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Vertex { pub position: [f32; 3], pub normal: [f32; 3], pub material: u32 }
#[derive(Default)]
pub struct Mesh { pub vertices: Vec<Vertex>, pub indices: Vec<u32> }
const FACES: [([i32;3], [[i32;3];4]);6] = [
([1,0,0], [[1,0,0],[1,1,0],[1,1,1],[1,0,1]]),
([-1,0,0], [[0,0,1],[0,1,1],[0,1,0],[0,0,0]]),
([0,1,0], [[0,1,1],[1,1,1],[1,1,0],[0,1,0]]),
([0,-1,0], [[0,0,0],[1,0,0],[1,0,1],[0,0,1]]),
([0,0,1], [[1,0,1],[1,1,1],[0,1,1],[0,0,1]]),
([0,0,-1], [[0,0,0],[0,1,0],[1,1,0],[1,0,0]])];
pub fn mesh_chunk(blocks: &[u16]) -> Result<Mesh, &'static str> {
    if blocks.len() != VOLUME { return Err("invalid chunk size"); }
    let mut mesh = Mesh::default();
    let get = |x:i32,y:i32,z:i32| -> u16 {
        if [x,y,z].iter().any(|&v| v<0 || v>=SIDE as i32) { return 0; }
        blocks[x as usize + SIDE*(y as usize + SIDE*z as usize)]
    };
    for z in 0..SIDE as i32 { for y in 0..SIDE as i32 { for x in 0..SIDE as i32 {
        let material = get(x,y,z);
        if material == 0 { continue; }
        for (n, corners) in FACES {
            if get(x+n[0],y+n[1],z+n[2]) != 0 { continue; }
            let base = mesh.vertices.len() as u32;
            for c in corners {
                mesh.vertices.push(Vertex { position: [(x+c[0]) as f32,(y+c[1]) as f32,(z+c[2]) as f32], normal: n.map(|v| v as f32), material: material as u32 });
            }
            mesh.indices.extend_from_slice(&[base,base+1,base+2,base,base+2,base+3]);
        }
    }}}
    Ok(mesh)
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn empty() { assert!(mesh_chunk(&[0;VOLUME]).unwrap().indices.is_empty()); }
    #[test] fn single() { let mut b=[0;VOLUME]; b[0]=1; assert_eq!(mesh_chunk(&b).unwrap().indices.len(),36); }
    #[test] fn adjacent() { let mut b=[0;VOLUME]; b[0]=1;b[1]=1; assert_eq!(mesh_chunk(&b).unwrap().indices.len(),60); }
    #[test] fn solid() { assert_eq!(mesh_chunk(&[1;VOLUME]).unwrap().indices.len(),6*SIDE*SIDE*6); }
    #[test] fn invalid() { assert!(mesh_chunk(&[]).is_err()); }
}
