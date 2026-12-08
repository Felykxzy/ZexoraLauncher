use crate::{Mesh, Vertex, SIDE, VOLUME};
pub fn greedy_mesh(blocks: &[u16]) -> Result<Mesh, &'static str> {
    greedy_mesh_with_neighbors(blocks, &[0; 6*SIDE*SIDE])
}
/// Neighbor planes ordered -X,+X,-Y,+Y,-Z,+Z; index u+SIDE*v.
pub fn greedy_mesh_with_neighbors(blocks: &[u16], neighbors: &[u16]) -> Result<Mesh, &'static str> {
    if neighbors.len()!=6*SIDE*SIDE { return Err("invalid neighbor size"); }
    if blocks.len()!=VOLUME { return Err("invalid chunk size"); }
    let mut mesh=Mesh::default();
    let get=|p:[i32;3]| -> u16 {
        if p.iter().any(|&v| v<0 || v>=SIDE as i32) { return 0; }
        blocks[p[0] as usize+SIDE*(p[1] as usize+SIDE*p[2] as usize)]
    };
    for d in 0..3 {
        let u=(d+1)%3; let v=(d+2)%3;
        for slice in -1..SIDE as i32 {
            let mut mask=[(0u16,0i32);SIDE*SIDE];
            for j in 0..SIDE { for i in 0..SIDE {
                let mut p=[0;3]; p[d]=slice;p[u]=i as i32;p[v]=j as i32;
                let a=if slice == -1 { neighbors[(2*d)*SIDE*SIDE+i+SIDE*j] } else {get(p)};
                p[d]+=1;
                let b=if slice == SIDE as i32-1 {neighbors[(2*d+1)*SIDE*SIDE+i+SIDE*j]} else {get(p)};
                mask[i+SIDE*j]=match (a,b) {
                    (a,0) if a!=0 && slice>=0 => (a,1),
                    (0,b) if b!=0 && slice<SIDE as i32-1 => (b,-1),
                    _ => (0,0)
                };
            }}
            for j in 0..SIDE { let mut i=0; while i<SIDE {
                let cell=mask[i+SIDE*j];
                if cell.0==0 {i+=1;continue;}
                let mut w=1;
                while i+w<SIDE && mask[i+w+SIDE*j]==cell {w+=1;}
                let mut h=1;
                while j+h<SIDE && (0..w).all(|k|mask[i+k+SIDE*(j+h)]==cell) {h+=1;}
                let mut p=[0f32;3];p[d]=(slice+1) as f32;p[u]=i as f32;p[v]=j as f32;
                let mut q=p;q[u]+=w as f32;
                let mut r=q;r[v]+=h as f32;
                let mut s=p;s[v]+=h as f32;
                let mut n=[0f32;3];n[d]=cell.1 as f32;
                let base=mesh.vertices.len() as u32;
                for position in [p,q,r,s] {mesh.vertices.push(Vertex{position,normal:n,material:cell.0 as u32});}
                let order=if cell.1>0 {[0,1,2,0,2,3]} else {[0,2,1,0,3,2]};
                mesh.indices.extend(order.map(|x|base+x));
                for y in j..j+h {for x in i..i+w {mask[x+SIDE*y]=(0,0);}}
                i+=w;
            }}
        }
    }
    Ok(mesh)
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn solid_neighbors(){assert!(greedy_mesh_with_neighbors(&[1;VOLUME], &[1;6*SIDE*SIDE]).unwrap().indices.is_empty());}
    #[test] fn no_foreign_faces(){assert!(greedy_mesh_with_neighbors(&[0;VOLUME], &[1;6*SIDE*SIDE]).unwrap().indices.is_empty());}
    #[test] fn each_boundary(){for face in 0..6 {let mut n=[0;6*SIDE*SIDE];n[face*SIDE*SIDE..(face+1)*SIDE*SIDE].fill(2);let m=greedy_mesh_with_neighbors(&[1;VOLUME],&n).unwrap();assert_eq!(m.indices.len(),30);let mut normal=[0.;3];normal[face/2]=if face%2==0{-1.}else{1.};assert!(m.vertices.iter().all(|v|v.normal!=normal));}}
    #[test] fn invalid_neighbors(){assert!(greedy_mesh_with_neighbors(&[1;VOLUME],&[]).is_err());}
    #[test] fn empty(){assert!(greedy_mesh(&[0;VOLUME]).unwrap().indices.is_empty());}
    #[test] fn solid(){let m=greedy_mesh(&[1;VOLUME]).unwrap();assert_eq!(m.vertices.len(),24);assert_eq!(m.indices.len(),36);}
    #[test] fn adjacent(){let mut b=[0;VOLUME];b[0]=1;b[1]=1;assert_eq!(greedy_mesh(&b).unwrap().indices.len(),36);}
    #[test] fn materials(){let mut b=[0;VOLUME];b[0]=1;b[1]=2;assert_eq!(greedy_mesh(&b).unwrap().indices.len(),60);}
    #[test] fn invalid(){assert!(greedy_mesh(&[]).is_err());}
    #[test] fn winding(){let m=greedy_mesh(&[1;VOLUME]).unwrap();for t in m.indices.chunks_exact(3){let a=m.vertices[t[0] as usize];let b=m.vertices[t[1] as usize];let c=m.vertices[t[2] as usize];let x=std::array::from_fn::<_,3,_>(|i|b.position[i]-a.position[i]);let y=std::array::from_fn::<_,3,_>(|i|c.position[i]-a.position[i]);let n=[x[1]*y[2]-x[2]*y[1],x[2]*y[0]-x[0]*y[2],x[0]*y[1]-x[1]*y[0]];assert!((0..3).map(|i|n[i]*a.normal[i]).sum::<f32>()>0.0);}}
}
