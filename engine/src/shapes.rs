//! Shape-aware mesher ("v2"): per-face UVs, render layers and cross-shaped plants.
//!
//! The original greedy mesher only emits merged full cubes. This mesher emits one quad per visible face so
//! every quad can carry its own UVs, which a textured atlas needs. Faces are culled with the usual rules:
//! a face is hidden when the neighbour is a full cube that is opaque or of the same block.
//!
//! Material encoding (u16, air = 0):
//! - bits 0..=11  texture index (never 0)
//! - bits 12..=13 render layer: 0 opaque, 1 cutout, 2 translucent
//! - bit 14       shape: 0 full cube, 1 cross (two crossed double-sided quads, e.g. grass and flowers)
use crate::{SIDE, VOLUME};

pub const TEXTURE_MASK: u16 = 0x0FFF;
pub const LAYER_OPAQUE: u32 = 0;
pub const LAYER_CUTOUT: u32 = 1;
pub const LAYER_TRANSLUCENT: u32 = 2;
pub const LAYER_COUNT: usize = 3;

pub fn encode(texture: u16, layer: u32, cross: bool) -> Result<u16, &'static str> {
    if texture == 0 || texture > TEXTURE_MASK { return Err("texture index out of range"); }
    if layer as usize >= LAYER_COUNT { return Err("invalid layer"); }
    Ok(texture | ((layer as u16) << 12) | ((cross as u16) << 14))
}

fn texture_of(m: u16) -> u32 { (m & TEXTURE_MASK) as u32 }
fn layer_of(m: u16) -> u32 { ((m >> 12) & 3) as u32 }
fn is_cross(m: u16) -> bool { (m >> 14) & 1 == 1 }
fn is_cube(m: u16) -> bool { m != 0 && !is_cross(m) }

/// A neighbour hides this block's face when it is a full cube that is opaque or the same block.
fn hides(own: u16, neighbour: u16) -> bool {
    is_cube(neighbour) && (layer_of(neighbour) == LAYER_OPAQUE || neighbour == own)
}

#[repr(C)]
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct VertexV2 {
    pub position: [f32; 3],
    pub normal: [f32; 3],
    pub uv: [f32; 2],
    pub texture: u32,
    pub layer: u32,
}

#[derive(Default, Debug)]
pub struct MeshV2 {
    pub vertices: Vec<VertexV2>,
    pub indices: [Vec<u32>; LAYER_COUNT],
}

impl MeshV2 {
    pub fn index_count(&self) -> usize { self.indices.iter().map(Vec::len).sum() }
}

/// Same corner layout and outward winding as the original mesher.
const FACES: [([i32; 3], [[i32; 3]; 4]); 6] = [
    ([1, 0, 0], [[1, 0, 0], [1, 1, 0], [1, 1, 1], [1, 0, 1]]),
    ([-1, 0, 0], [[0, 0, 1], [0, 1, 1], [0, 1, 0], [0, 0, 0]]),
    ([0, 1, 0], [[0, 1, 1], [1, 1, 1], [1, 1, 0], [0, 1, 0]]),
    ([0, -1, 0], [[0, 0, 0], [1, 0, 0], [1, 0, 1], [0, 0, 1]]),
    ([0, 0, 1], [[1, 0, 1], [1, 1, 1], [0, 1, 1], [0, 0, 1]]),
    ([0, 0, -1], [[0, 0, 0], [0, 1, 0], [1, 1, 0], [1, 0, 0]]),
];

/// Two diagonal planes of a cross plant, corners in unit-cube coordinates.
const CROSS: [[[f32; 3]; 4]; 2] = [
    [[0., 0., 0.], [1., 0., 1.], [1., 1., 1.], [0., 1., 0.]],
    [[1., 0., 0.], [0., 0., 1.], [0., 1., 1.], [1., 1., 0.]],
];

/// Block lookup inside the chunk, with the six neighbour planes outside it.
/// Plane layout matches `greedy_mesh_with_neighbors`: -X,+X,-Y,+Y,-Z,+Z, index u + SIDE*v.
struct Grid<'a> {
    blocks: &'a [u16],
    halo: &'a [u16],
}

impl Grid<'_> {
    fn at(&self, p: [i32; 3]) -> u16 {
        let inside = |v: i32| (0..SIDE as i32).contains(&v);
        if p.iter().all(|&v| inside(v)) {
            return self.blocks[p[0] as usize + SIDE * (p[1] as usize + SIDE * p[2] as usize)];
        }
        // Face neighbours leave the chunk along exactly one axis.
        let Some(d) = (0..3).find(|&k| !inside(p[k])) else { return 0 };
        let (u, v) = ((d + 1) % 3, (d + 2) % 3);
        if !inside(p[u]) || !inside(p[v]) { return 0; }
        let side = if p[d] < 0 { 0 } else { 1 };
        self.halo[(2 * d + side) * SIDE * SIDE + p[u] as usize + SIDE * p[v] as usize]
    }
}

pub fn mesh_shapes(blocks: &[u16], halo: &[u16]) -> Result<MeshV2, &'static str> {
    if blocks.len() != VOLUME { return Err("invalid chunk size"); }
    if halo.len() != 6 * SIDE * SIDE { return Err("invalid neighbor size"); }
    let grid = Grid { blocks, halo };
    let mut mesh = MeshV2::default();
    for z in 0..SIDE as i32 {
        for y in 0..SIDE as i32 {
            for x in 0..SIDE as i32 {
                let m = grid.at([x, y, z]);
                if m == 0 { continue; }
                let origin = [x as f32, y as f32, z as f32];
                if is_cross(m) {
                    emit_cross(&mut mesh, m, origin);
                    continue;
                }
                for (n, corners) in FACES {
                    if hides(m, grid.at([x + n[0], y + n[1], z + n[2]])) { continue; }
                    emit_quad(&mut mesh, m, origin, n, corners);
                }
            }
        }
    }
    Ok(mesh)
}

fn push_vertex(mesh: &mut MeshV2, m: u16, position: [f32; 3], normal: [f32; 3], uv: [f32; 2]) {
    mesh.vertices.push(VertexV2 { position, normal, uv, texture: texture_of(m), layer: layer_of(m) });
}

fn emit_quad(mesh: &mut MeshV2, m: u16, origin: [f32; 3], n: [i32; 3], corners: [[i32; 3]; 4]) {
    let d = n.iter().position(|&v| v != 0).unwrap();
    let (a, b) = ((d + 1) % 3, (d + 2) % 3);
    let base = mesh.vertices.len() as u32;
    for c in corners {
        let position = [origin[0] + c[0] as f32, origin[1] + c[1] as f32, origin[2] + c[2] as f32];
        let uv = [c[a] as f32, 1.0 - c[b] as f32];
        push_vertex(mesh, m, position, n.map(|v| v as f32), uv);
    }
    mesh.indices[layer_of(m) as usize].extend_from_slice(&[base, base + 1, base + 2, base, base + 2, base + 3]);
}

fn emit_cross(mesh: &mut MeshV2, m: u16, origin: [f32; 3]) {
    for (plane, corners) in CROSS.iter().enumerate() {
        let e1 = sub(corners[1], corners[0]);
        let e2 = sub(corners[2], corners[0]);
        let normal = normalize(cross(e1, e2));
        for back in [false, true] {
            let sign = if back { -1.0 } else { 1.0 };
            let base = mesh.vertices.len() as u32;
            for c in corners {
                let position = [origin[0] + c[0], origin[1] + c[1], origin[2] + c[2]];
                // Along-plane coordinate: plane 0 runs (0,0,0)->(1,0,1), plane 1 runs (1,0,0)->(0,0,1).
                let t = if plane == 0 { (c[0] + c[2]) / 2.0 } else { (1.0 - c[0] + c[2]) / 2.0 };
                push_vertex(mesh, m, position, normal.map(|v| v * sign), [t, 1.0 - c[1]]);
            }
            let order = if back { [0, 2, 1, 0, 3, 2] } else { [0, 1, 2, 0, 2, 3] };
            let layer = layer_of(m) as usize;
            mesh.indices[layer].extend(order.map(|x| base + x));
        }
    }
}

/// Binary layout for the JNI boundary, all little-endian:
/// u32 vertex count, then u32 index counts for the opaque, cutout and translucent layers,
/// then the vertices (10 values of 4 bytes: position x3, normal x3, uv x2, texture, layer),
/// then the indices of all layers in that order.
pub const HEADER_BYTES: usize = 16;
pub const VERTEX_BYTES: usize = 40;

pub fn to_bytes(mesh: &MeshV2) -> Vec<u8> {
    let mut out = Vec::with_capacity(HEADER_BYTES + mesh.vertices.len() * VERTEX_BYTES + mesh.index_count() * 4);
    out.extend((mesh.vertices.len() as u32).to_le_bytes());
    for layer in &mesh.indices {
        out.extend((layer.len() as u32).to_le_bytes());
    }
    for v in &mesh.vertices {
        for f in v.position.into_iter().chain(v.normal).chain(v.uv) {
            out.extend(f.to_le_bytes());
        }
        out.extend(v.texture.to_le_bytes());
        out.extend(v.layer.to_le_bytes());
    }
    for layer in &mesh.indices {
        for i in layer {
            out.extend(i.to_le_bytes());
        }
    }
    out
}

pub fn from_bytes(bytes: &[u8]) -> Result<MeshV2, &'static str> {
    let word = |at: usize| -> Result<[u8; 4], &'static str> {
        bytes.get(at..at + 4).map(|w| w.try_into().unwrap()).ok_or("truncated mesh")
    };
    let vertex_count = u32::from_le_bytes(word(0)?) as usize;
    let mut counts = [0usize; LAYER_COUNT];
    for (i, c) in counts.iter_mut().enumerate() {
        *c = u32::from_le_bytes(word(4 + 4 * i)?) as usize;
    }
    let vertices_at = HEADER_BYTES;
    let indices_at = vertices_at + vertex_count * VERTEX_BYTES;
    if bytes.len() != indices_at + counts.iter().sum::<usize>() * 4 {
        return Err("mesh size does not match its header");
    }
    let mut mesh = MeshV2::default();
    for k in 0..vertex_count {
        let at = vertices_at + k * VERTEX_BYTES;
        let f = |j: usize| -> Result<f32, &'static str> { Ok(f32::from_le_bytes(word(at + 4 * j)?)) };
        mesh.vertices.push(VertexV2 {
            position: [f(0)?, f(1)?, f(2)?],
            normal: [f(3)?, f(4)?, f(5)?],
            uv: [f(6)?, f(7)?],
            texture: u32::from_le_bytes(word(at + 32)?),
            layer: u32::from_le_bytes(word(at + 36)?),
        });
    }
    let mut at = indices_at;
    for (layer, count) in counts.iter().enumerate() {
        for _ in 0..*count {
            mesh.indices[layer].push(u32::from_le_bytes(word(at)?));
            at += 4;
        }
    }
    Ok(mesh)
}

fn sub(a: [f32; 3], b: [f32; 3]) -> [f32; 3] { [a[0] - b[0], a[1] - b[1], a[2] - b[2]] }
fn cross(a: [f32; 3], b: [f32; 3]) -> [f32; 3] {
    [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]
}
fn normalize(v: [f32; 3]) -> [f32; 3] {
    let len = (v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).sqrt();
    [v[0] / len, v[1] / len, v[2] / len]
}

#[cfg(test)]
mod tests {
    use super::*;

    fn idx(x: usize, y: usize, z: usize) -> usize { x + SIDE * (y + SIDE * z) }
    fn blocks() -> [u16; VOLUME] { [0; VOLUME] }
    fn no_halo() -> [u16; 6 * SIDE * SIDE] { [0; 6 * SIDE * SIDE] }
    fn stone() -> u16 { encode(1, LAYER_OPAQUE, false).unwrap() }
    fn leaves() -> u16 { encode(2, LAYER_CUTOUT, false).unwrap() }
    fn water(texture: u16) -> u16 { encode(texture, LAYER_TRANSLUCENT, false).unwrap() }
    fn grass() -> u16 { encode(5, LAYER_CUTOUT, true).unwrap() }

    fn assert_winding_matches_normals(m: &MeshV2) {
        for layer in &m.indices {
            for t in layer.chunks_exact(3) {
                let a = m.vertices[t[0] as usize];
                let b = m.vertices[t[1] as usize];
                let c = m.vertices[t[2] as usize];
                let n = cross(sub(b.position, a.position), sub(c.position, a.position));
                let dot: f32 = (0..3).map(|i| n[i] * a.normal[i]).sum();
                assert!(dot > 0.0, "triangle winds against its normal");
            }
        }
    }

    fn assert_uv_in_range(m: &MeshV2) {
        for v in &m.vertices {
            assert!(v.uv[0] >= 0.0 && v.uv[0] <= 1.0 && v.uv[1] >= 0.0 && v.uv[1] <= 1.0, "uv {:?}", v.uv);
        }
    }

    #[test]
    fn encoding_round_trips() {
        let m = encode(77, LAYER_TRANSLUCENT, true).unwrap();
        assert_eq!(texture_of(m), 77);
        assert_eq!(layer_of(m), LAYER_TRANSLUCENT);
        assert!(is_cross(m));
        assert!(encode(0, LAYER_OPAQUE, false).is_err(), "texture 0 is air");
        assert!(encode(TEXTURE_MASK + 1, LAYER_OPAQUE, false).is_err());
        assert!(encode(1, 3, false).is_err(), "layer 3 does not exist");
    }

    #[test]
    fn single_opaque_cube_has_six_faces_with_uvs() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = stone();
        let m = mesh_shapes(&b, &no_halo()).unwrap();
        assert_eq!(m.vertices.len(), 24);
        assert_eq!(m.indices[LAYER_OPAQUE as usize].len(), 36);
        assert!(m.indices[LAYER_CUTOUT as usize].is_empty());
        assert!(m.vertices.iter().all(|v| v.texture == 1 && v.layer == LAYER_OPAQUE));
        assert_uv_in_range(&m);
        assert_winding_matches_normals(&m);
    }

    #[test]
    fn adjacent_opaque_cubes_hide_the_shared_face() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = stone();
        b[idx(5, 4, 4)] = stone();
        let m = mesh_shapes(&b, &no_halo()).unwrap();
        assert_eq!(m.indices[LAYER_OPAQUE as usize].len(), 10 * 6);
        assert_winding_matches_normals(&m);
    }

    #[test]
    fn cutout_cube_next_to_opaque_cube_loses_the_shared_face() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = leaves();
        b[idx(5, 4, 4)] = stone();
        let m = mesh_shapes(&b, &no_halo()).unwrap();
        assert_eq!(m.indices[LAYER_CUTOUT as usize].len(), 5 * 6, "leaves lose the face touching stone");
        assert_eq!(m.indices[LAYER_OPAQUE as usize].len(), 6 * 6, "stone keeps its faces, leaves do not hide them");
        assert_winding_matches_normals(&m);
    }

    #[test]
    fn same_cutout_blocks_hide_each_other() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = leaves();
        b[idx(4, 5, 4)] = leaves();
        let m = mesh_shapes(&b, &no_halo()).unwrap();
        assert_eq!(m.indices[LAYER_CUTOUT as usize].len(), 10 * 6);
    }

    #[test]
    fn different_translucent_blocks_keep_both_faces() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = water(3);
        b[idx(5, 4, 4)] = water(4);
        let m = mesh_shapes(&b, &no_halo()).unwrap();
        assert_eq!(m.indices[LAYER_TRANSLUCENT as usize].len(), 12 * 6, "water next to a different water keeps its face");
        assert_winding_matches_normals(&m);
    }

    #[test]
    fn same_translucent_blocks_hide_the_shared_face() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = water(3);
        b[idx(5, 4, 4)] = water(3);
        let m = mesh_shapes(&b, &no_halo()).unwrap();
        assert_eq!(m.indices[LAYER_TRANSLUCENT as usize].len(), 10 * 6);
    }

    #[test]
    fn cross_plant_is_two_double_sided_planes_and_ignores_neighbours() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = grass();
        let alone = mesh_shapes(&b, &no_halo()).unwrap();
        assert_eq!(alone.vertices.len(), 16);
        assert_eq!(alone.indices[LAYER_CUTOUT as usize].len(), 24);
        assert_uv_in_range(&alone);
        assert_winding_matches_normals(&alone);
        for v in &alone.vertices {
            let len: f32 = v.normal.iter().map(|x| x * x).sum::<f32>().sqrt();
            assert!((len - 1.0).abs() < 1e-5, "normal is not unit length");
        }
        // A grass plant next to stone is still drawn in full.
        b[idx(5, 4, 4)] = stone();
        let next_to_stone = mesh_shapes(&b, &no_halo()).unwrap();
        assert_eq!(next_to_stone.indices[LAYER_CUTOUT as usize].len(), 24);
    }

    #[test]
    fn neighbour_planes_outside_the_chunk_hide_boundary_faces() {
        // -X plane: the face of the block at x=0 touching x=-1 is hidden by opaque stone there.
        let mut b = blocks();
        b[idx(0, 5, 5)] = stone();
        let mut halo = no_halo();
        for i in 0..SIDE * SIDE { halo[i] = stone(); }
        let m = mesh_shapes(&b, &halo).unwrap();
        assert_eq!(m.indices[LAYER_OPAQUE as usize].len(), 5 * 6);
        // +X plane: same for x=15.
        let mut b = blocks();
        b[idx(15, 5, 5)] = stone();
        let mut halo = no_halo();
        for i in 0..SIDE * SIDE { halo[SIDE * SIDE + i] = stone(); }
        let m = mesh_shapes(&b, &halo).unwrap();
        assert_eq!(m.indices[LAYER_OPAQUE as usize].len(), 5 * 6);
    }

    #[test]
    fn air_produces_nothing() {
        let m = mesh_shapes(&blocks(), &no_halo()).unwrap();
        assert!(m.vertices.is_empty());
        assert_eq!(m.index_count(), 0);
    }

    #[test]
    fn invalid_sizes_are_rejected() {
        assert!(mesh_shapes(&[], &no_halo()).is_err());
        assert!(mesh_shapes(&blocks(), &[]).is_err());
    }

    #[test]
    fn byte_format_round_trips_every_layer() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = stone();
        b[idx(5, 4, 4)] = leaves();
        b[idx(4, 5, 4)] = water(3);
        b[idx(4, 4, 5)] = grass();
        let mesh = mesh_shapes(&b, &no_halo()).unwrap();
        let bytes = to_bytes(&mesh);
        assert_eq!(bytes.len(), HEADER_BYTES + mesh.vertices.len() * VERTEX_BYTES + mesh.index_count() * 4);
        let back = from_bytes(&bytes).unwrap();
        assert_eq!(back.vertices, mesh.vertices);
        assert_eq!(back.indices, mesh.indices);
        assert!(from_bytes(&bytes[..bytes.len() - 1]).is_err(), "truncated data is rejected");
    }
}
