//! Model-driven native mesher ("shapes").
//!
//! Java registers one `Model` per block state id (0 is air). A model is a list of quads with corners in
//! block-local coordinates (0..=1), UVs, a texture index, a render layer, a tint and an optional cull direction.
//! The mesher places each block's quads at its position and drops a quad when its cull neighbour is a full
//! opaque cube, or the same full block (the usual face-culling rules). Output is split into three index lists:
//! opaque, cutout and translucent.
//!
//! Corner order: counter-clockwise when seen from the side the quad faces (its normal). Cull directions index
//! `FACES`: 0 +X, 1 -X, 2 +Y, 3 -Y, 4 +Z, 5 -Z. `NO_CULL` (-1) means the quad is never hidden.
use crate::{SIDE, VOLUME};

pub const LAYER_OPAQUE: u32 = 0;
pub const LAYER_CUTOUT: u32 = 1;
pub const LAYER_TRANSLUCENT: u32 = 2;
pub const LAYER_COUNT: usize = 3;
pub const NO_CULL: i32 = -1;
pub const WHITE: u32 = 0xFFFF_FFFF;

const FACES: [([i32; 3], [[i32; 3]; 4]); 6] = [
    ([1, 0, 0], [[1, 0, 0], [1, 1, 0], [1, 1, 1], [1, 0, 1]]),
    ([-1, 0, 0], [[0, 0, 1], [0, 1, 1], [0, 1, 0], [0, 0, 0]]),
    ([0, 1, 0], [[0, 1, 1], [1, 1, 1], [1, 1, 0], [0, 1, 0]]),
    ([0, -1, 0], [[0, 0, 0], [1, 0, 0], [1, 0, 1], [0, 0, 1]]),
    ([0, 0, 1], [[1, 0, 1], [1, 1, 1], [0, 1, 1], [0, 0, 1]]),
    ([0, 0, -1], [[0, 0, 0], [0, 1, 0], [1, 1, 0], [1, 0, 0]]),
];

#[derive(Clone, Debug, PartialEq)]
pub struct Quad {
    pub corners: [[f32; 3]; 4],
    pub uv: [[f32; 2]; 4],
    pub texture: u32,
    pub layer: u32,
    pub tint: u32,
    pub cull: i32,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Model {
    /// Covers the whole block (used by the culling rules).
    pub full_cube: bool,
    /// Full cube that hides its neighbours' faces.
    pub full_opaque: bool,
    pub quads: Vec<Quad>,
}

/// Index is the block state id. Entry 0 is air and must stay empty.
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Registry {
    pub models: Vec<Model>,
}

fn face_uv(corner: [f32; 3], dir: usize) -> [f32; 2] {
    let d = FACES[dir].0.iter().position(|&v| v != 0).unwrap();
    let (a, b) = ((d + 1) % 3, (d + 2) % 3);
    [corner[a], 1.0 - corner[b]]
}

impl Model {
    /// A full block with one quad per face, culled by the neighbour in that direction.
    pub fn cube(texture: u32, layer: u32) -> Model {
        let quads = FACES
            .iter()
            .enumerate()
            .map(|(dir, (_, corners))| {
                let c = corners.map(|c| c.map(|v| v as f32));
                Quad { corners: c, uv: c.map(|p| face_uv(p, dir)), texture, layer, tint: WHITE, cull: dir as i32 }
            })
            .collect();
        Model { full_cube: true, full_opaque: layer == LAYER_OPAQUE, quads }
    }

    /// Two crossed planes, each drawn from both sides. Never culled (grass, flowers).
    pub fn cross(texture: u32, layer: u32) -> Model {
        const PLANES: [[[f32; 3]; 4]; 2] = [
            [[0., 0., 0.], [1., 0., 1.], [1., 1., 1.], [0., 1., 0.]],
            [[1., 0., 0.], [0., 0., 1.], [0., 1., 1.], [1., 1., 0.]],
        ];
        let mut quads = Vec::new();
        for (plane, c) in PLANES.iter().enumerate() {
            let t = |p: [f32; 3]| if plane == 0 { (p[0] + p[2]) / 2.0 } else { (1.0 - p[0] + p[2]) / 2.0 };
            let front = *c;
            let back = [c[3], c[2], c[1], c[0]];
            for corners in [front, back] {
                quads.push(Quad {
                    corners,
                    uv: corners.map(|p| [t(p), 1.0 - p[1]]),
                    texture,
                    layer,
                    tint: WHITE,
                    cull: NO_CULL,
                });
            }
        }
        Model { full_cube: false, full_opaque: false, quads }
    }
}

impl Registry {
    fn model(&self, id: u16) -> Option<&Model> {
        self.models.get(id as usize)
    }
}

/// True when the neighbour's face hides this block's face: a full cube that is opaque, or the same full block.
fn hides(registry: &Registry, own: u16, neighbour: u16) -> bool {
    if neighbour == 0 {
        return false;
    }
    match registry.model(neighbour) {
        Some(m) => m.full_cube && (m.full_opaque || neighbour == own),
        None => false,
    }
}

#[repr(C)]
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct VertexV2 {
    pub position: [f32; 3],
    pub normal: [f32; 3],
    pub uv: [f32; 2],
    pub texture: u32,
    pub layer: u32,
    pub tint: u32,
}

#[derive(Default, Debug)]
pub struct MeshV2 {
    pub vertices: Vec<VertexV2>,
    pub indices: [Vec<u32>; LAYER_COUNT],
}

impl MeshV2 {
    pub fn index_count(&self) -> usize {
        self.indices.iter().map(Vec::len).sum()
    }
}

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
        let Some(d) = (0..3).find(|&k| !inside(p[k])) else { return 0 };
        let (u, v) = ((d + 1) % 3, (d + 2) % 3);
        if !inside(p[u]) || !inside(p[v]) {
            return 0;
        }
        let side = if p[d] < 0 { 0 } else { 1 };
        self.halo[(2 * d + side) * SIDE * SIDE + p[u] as usize + SIDE * p[v] as usize]
    }
}

pub fn mesh_shapes(blocks: &[u16], halo: &[u16], registry: &Registry) -> Result<MeshV2, &'static str> {
    if blocks.len() != VOLUME {
        return Err("invalid chunk size");
    }
    if halo.len() != 6 * SIDE * SIDE {
        return Err("invalid neighbor size");
    }
    let grid = Grid { blocks, halo };
    let mut mesh = MeshV2::default();
    for z in 0..SIDE as i32 {
        for y in 0..SIDE as i32 {
            for x in 0..SIDE as i32 {
                let id = grid.at([x, y, z]);
                if id == 0 {
                    continue;
                }
                let model = registry.model(id).ok_or("block state has no model")?;
                if model.quads.is_empty() {
                    return Err("block state has no model");
                }
                let origin = [x as f32, y as f32, z as f32];
                for q in &model.quads {
                    if q.cull >= 0 {
                        let n = FACES[q.cull as usize].0;
                        if hides(registry, id, grid.at([x + n[0], y + n[1], z + n[2]])) {
                            continue;
                        }
                    }
                    emit_quad(&mut mesh, q, origin);
                }
            }
        }
    }
    Ok(mesh)
}

fn emit_quad(mesh: &mut MeshV2, q: &Quad, origin: [f32; 3]) {
    let c = q.corners;
    // Newell normal over all four corners, so a degenerate first triangle cannot zero the normal.
    let mut n = [0.0f32; 3];
    for k in 0..4 {
        let (a, b) = (c[k], c[(k + 1) % 4]);
        n[0] += (a[1] - b[1]) * (a[2] + b[2]);
        n[1] += (a[2] - b[2]) * (a[0] + b[0]);
        n[2] += (a[0] - b[0]) * (a[1] + b[1]);
    }
    let normal = normalize(n);
    let base = mesh.vertices.len() as u32;
    for k in 0..4 {
        let p = c[k];
        mesh.vertices.push(VertexV2{
            position: [origin[0] + p[0], origin[1] + p[1], origin[2] + p[2]],
            normal,
            uv: q.uv[k],
            texture: q.texture,
            layer: q.layer,
            tint: q.tint,
        });
    }
    mesh.indices[q.layer as usize].extend_from_slice(&[base, base + 1, base + 2, base, base + 2, base + 3]);
}

/// Binary layout of a mesh for the JNI boundary, all little-endian:
/// u32 vertex count, u32 index count per layer (opaque, cutout, translucent), vertices (11 values of 4 bytes:
/// position x3, normal x3, uv x2, texture, layer, tint), then the indices of all layers in that order.
pub const HEADER_BYTES: usize = 16;
pub const VERTEX_BYTES: usize = 44;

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
        out.extend(v.tint.to_le_bytes());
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
            tint: u32::from_le_bytes(word(at + 40)?),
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

/// Binary registry table, all little-endian:
/// u32 model count; per model: u8 flags (bit 0 full_cube, bit 1 full_opaque), u32 quad count;
/// per quad: 12 f32 corners, 8 f32 uv, u32 texture, u32 layer, u32 tint, i32 cull.
pub fn encode_registry(registry: &Registry) -> Vec<u8> {
    let mut out = Vec::new();
    out.extend((registry.models.len() as u32).to_le_bytes());
    for m in &registry.models {
        out.push((m.full_cube as u8) | ((m.full_opaque as u8) << 1));
        out.extend((m.quads.len() as u32).to_le_bytes());
        for q in &m.quads {
            for p in q.corners {
                for f in p {
                    out.extend(f.to_le_bytes());
                }
            }
            for p in q.uv {
                for f in p {
                    out.extend(f.to_le_bytes());
                }
            }
            out.extend(q.texture.to_le_bytes());
            out.extend(q.layer.to_le_bytes());
            out.extend(q.tint.to_le_bytes());
            out.extend(q.cull.to_le_bytes());
        }
    }
    out
}

pub fn parse_registry(bytes: &[u8]) -> Result<Registry, &'static str> {
    let mut at = 0usize;
    let mut take = |n: usize| -> Result<&[u8], &'static str> {
        let s = bytes.get(at..at + n).ok_or("truncated registry")?;
        at += n;
        Ok(s)
    };
    let u32_of = |s: &[u8]| u32::from_le_bytes(s.try_into().unwrap());
    let f32_of = |s: &[u8]| f32::from_le_bytes(s.try_into().unwrap());
    let model_count = u32_of(take(4)?) as usize;
    let mut models = Vec::with_capacity(model_count.min(4096));
    for _ in 0..model_count {
        let flags = take(1)?[0];
        if flags & !3 != 0 {
            return Err("unknown model flags");
        }
        let quad_count = u32_of(take(4)?) as usize;
        let mut quads = Vec::with_capacity(quad_count.min(4096));
        for _ in 0..quad_count {
            let mut corners = [[0f32; 3]; 4];
            for p in corners.iter_mut() {
                for f in p.iter_mut() {
                    *f = f32_of(take(4)?);
                }
            }
            let mut uv = [[0f32; 2]; 4];
            for p in uv.iter_mut() {
                for f in p.iter_mut() {
                    *f = f32_of(take(4)?);
                }
            }
            let texture = u32_of(take(4)?);
            let layer = u32_of(take(4)?);
            let tint = u32_of(take(4)?);
            let cull = i32::from_le_bytes(take(4)?.try_into().unwrap());
            if layer as usize >= LAYER_COUNT {
                return Err("invalid layer in registry");
            }
            if cull < NO_CULL || cull >= 6 {
                return Err("invalid cull direction in registry");
            }
            quads.push(Quad { corners, uv, texture, layer, tint, cull });
        }
        models.push(Model { full_cube: flags & 1 != 0, full_opaque: flags & 2 != 0, quads });
    }
    if at != bytes.len() {
        return Err("registry has trailing bytes");
    }
    Ok(Registry { models })
}

fn sub(a: [f32; 3], b: [f32; 3]) -> [f32; 3] {
    [a[0] - b[0], a[1] - b[1], a[2] - b[2]]
}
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

    const STONE: u16 = 1;
    const LEAVES: u16 = 2;
    const WATER_A: u16 = 3;
    const WATER_B: u16 = 4;
    const GRASS: u16 = 5;

    fn registry() -> Registry {
        Registry {
            models: vec![
                Model::default(),
                Model::cube(1, LAYER_OPAQUE),
                Model::cube(2, LAYER_CUTOUT),
                Model::cube(3, LAYER_TRANSLUCENT),
                Model::cube(4, LAYER_TRANSLUCENT),
                Model::cross(5, LAYER_CUTOUT),
            ],
        }
    }
    fn idx(x: usize, y: usize, z: usize) -> usize {
        x + SIDE * (y + SIDE * z)
    }
    fn blocks() -> [u16; VOLUME] {
        [0; VOLUME]
    }
    fn no_halo() -> [u16; 6 * SIDE * SIDE] {
        [0; 6 * SIDE * SIDE]
    }
    fn mesh(b: &[u16; VOLUME]) -> MeshV2 {
        mesh_shapes(b, &no_halo(), &registry()).unwrap()
    }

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

    #[test]
    fn single_cube_has_six_culled_faces_per_layer_opaque() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = STONE;
        let m = mesh(&b);
        assert_eq!(m.vertices.len(), 24);
        assert_eq!(m.indices[LAYER_OPAQUE as usize].len(), 36);
        assert!(m.indices[LAYER_CUTOUT as usize].is_empty());
        assert!(m.vertices.iter().all(|v| v.texture == 1 && v.layer == LAYER_OPAQUE && v.tint == WHITE));
        assert_winding_matches_normals(&m);
    }

    #[test]
    fn adjacent_opaque_cubes_hide_the_shared_face() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = STONE;
        b[idx(5, 4, 4)] = STONE;
        assert_eq!(mesh(&b).indices[LAYER_OPAQUE as usize].len(), 10 * 6);
    }

    #[test]
    fn cutout_cube_next_to_opaque_cube_loses_the_shared_face() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = LEAVES;
        b[idx(5, 4, 4)] = STONE;
        let m = mesh(&b);
        assert_eq!(m.indices[LAYER_CUTOUT as usize].len(), 5 * 6);
        assert_eq!(m.indices[LAYER_OPAQUE as usize].len(), 6 * 6);
        assert_winding_matches_normals(&m);
    }

    /// A box with its corners in the winding the mesher expects: CCW against the face normal.
    fn box_model(lo: [f32; 3], hi: [f32; 3], texture: u32, layer: u32, top_cull: i32) -> Model {
        let mut quads = Vec::new();
        for d in 0..3 {
            let (a, b) = ((d + 1) % 3, (d + 2) % 3);
            for positive in [true, false] {
                let fixed = if positive { hi[d] } else { lo[d] };
                let at = |u: f32, v: f32| {
                    let mut p = [0.0f32; 3];
                    p[d] = fixed;
                    p[a] = u;
                    p[b] = v;
                    p
                };
                let mut corners = [at(lo[a], lo[b]), at(hi[a], lo[b]), at(hi[a], hi[b]), at(lo[a], hi[b])];
                if !positive {
                    corners.reverse();
                }
                let dir = 2 * d + if positive { 0 } else { 1 };
                let cull = if dir == 2 { top_cull } else { dir as i32 };
                quads.push(Quad {
                    corners,
                    uv: corners.map(|p| [p[a], 1.0 - p[b]]),
                    texture,
                    layer,
                    tint: WHITE,
                    cull,
                });
            }
        }
        Model { full_cube: false, full_opaque: false, quads }
    }

    fn registry_with_slab() -> Registry {
        let mut r = registry();
        r.models.push(box_model([0.0; 3], [1.0, 0.5, 1.0], 6, LAYER_OPAQUE, NO_CULL));
        r
    }

    /// A plant: two crossed vertical quads with no culling, in the cutout layer, like short grass.
    fn cross_model() -> Model {
        let quad = |a: [f32; 3], b: [f32; 3]| Quad {
            corners: [[a[0], a[1], a[2]], [b[0], a[1], b[2]], [b[0], b[1], b[2]], [a[0], b[1], a[2]]],
            uv: [[0.0, 1.0], [1.0, 1.0], [1.0, 0.0], [0.0, 0.0]],
            texture: 7,
            layer: LAYER_CUTOUT,
            tint: WHITE,
            cull: NO_CULL,
        };
        Model { full_cube: false, full_opaque: false, quads: vec![quad([0.1, 0.0, 0.1], [0.9, 1.0, 0.9]), quad([0.1, 0.0, 0.9], [0.9, 1.0, 0.1])] }
    }

    #[test]
    fn a_plant_or_thin_block_next_to_a_cube_never_removes_its_faces() {
        // Regression: sections with plants become native only when plants are drawable. A non-full neighbour must
        // never remove a cube's face, so the total is exactly the cube alone plus the neighbour alone.
        let mut reg = registry();
        reg.models.push(cross_model()); // id 6
        reg.models.push(box_model([0.0; 3], [1.0, 0.125, 1.0], 6, LAYER_OPAQUE, NO_CULL)); // id 7: snow layer
        let count = |b: &[u16; VOLUME]| -> usize {
            mesh_shapes(b, &no_halo(), &reg).unwrap().indices.iter().map(|l| l.len()).sum()
        };
        let mut alone = blocks();
        alone[idx(4, 4, 4)] = STONE;
        let stone = count(&alone);
        for neighbour in [6u16, 7u16] {
            for (dx, dy, dz) in [(0i32, 1i32, 0i32), (1, 0, 0), (-1, 0, 0), (0, 0, 1), (0, 0, -1), (0, -1, 0)] {
                let at = [(4 + dx) as usize, (4 + dy) as usize, (4 + dz) as usize];
                let mut only = blocks();
                only[idx(at[0], at[1], at[2])] = neighbour;
                let mut both = alone;
                both[idx(at[0], at[1], at[2])] = neighbour;
                // The stone keeps every face. A snow layer loses the face that touches the stone (6 indices), except
                // when it sits below the stone: this test model leaves its top face unculled.
                let hidden_by_stone = if neighbour == 7 && dy != -1 { 6 } else { 0 };
                assert_eq!(count(&both), stone + count(&only) - hidden_by_stone, "neighbour {neighbour} at offset {dx},{dy},{dz} removed faces");
            }
        }
    }

    #[test]
    fn cube_under_a_slab_keeps_all_its_faces() {
        // A slab is not a full cube, so it must not hide the stone's top face. The slab's bottom is hidden by the stone.
        let slab: u16 = 6;
        let mut b = blocks();
        b[idx(4, 4, 4)] = STONE;
        b[idx(4, 5, 4)] = slab;
        let m = mesh_shapes(&b, &no_halo(), &registry_with_slab()).unwrap();
        assert_eq!(m.indices[LAYER_OPAQUE as usize].len(), (6 + 5) * 6);
        assert_winding_matches_normals(&m);
    }

    #[test]
    fn same_cutout_blocks_hide_each_other() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = LEAVES;
        b[idx(4, 5, 4)] = LEAVES;
        assert_eq!(mesh(&b).indices[LAYER_CUTOUT as usize].len(), 10 * 6);
    }

    #[test]
    fn different_translucent_blocks_keep_both_faces() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = WATER_A;
        b[idx(5, 4, 4)] = WATER_B;
        let m = mesh(&b);
        assert_eq!(m.indices[LAYER_TRANSLUCENT as usize].len(), 12 * 6);
        assert_winding_matches_normals(&m);
    }

    #[test]
    fn same_translucent_blocks_hide_the_shared_face() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = WATER_A;
        b[idx(5, 4, 4)] = WATER_A;
        assert_eq!(mesh(&b).indices[LAYER_TRANSLUCENT as usize].len(), 10 * 6);
    }

    #[test]
    fn cross_plant_is_four_uncullable_quads_and_ignores_neighbours() {
        let mut b = blocks();
        b[idx(4, 4, 4)] = GRASS;
        let alone = mesh(&b);
        assert_eq!(alone.vertices.len(), 16);
        assert_eq!(alone.indices[LAYER_CUTOUT as usize].len(), 24);
        assert_winding_matches_normals(&alone);
        b[idx(5, 4, 4)] = STONE;
        assert_eq!(mesh(&b).indices[LAYER_CUTOUT as usize].len(), 24, "a plant next to stone is still drawn");
    }

    #[test]
    fn tint_is_carried_to_every_vertex() {
        let mut reg = registry();
        reg.models[5].quads[0].tint = 0xFF00_FF00;
        let mut b = blocks();
        b[idx(4, 4, 4)] = GRASS;
        let m = mesh_shapes(&b, &no_halo(), &reg).unwrap();
        let tinted = m.vertices.iter().filter(|v| v.tint == 0xFF00_FF00).count();
        assert_eq!(tinted, 4, "only the first quad of the plant carries the tint");
    }

    #[test]
    fn neighbour_planes_outside_the_chunk_hide_boundary_faces() {
        let mut b = blocks();
        b[idx(0, 5, 5)] = STONE;
        let mut halo = no_halo();
        for i in 0..SIDE * SIDE {
            halo[i] = STONE;
        }
        let m = mesh_shapes(&b, &halo, &registry()).unwrap();
        assert_eq!(m.indices[LAYER_OPAQUE as usize].len(), 5 * 6);

        let mut b = blocks();
        b[idx(15, 5, 5)] = STONE;
        let mut halo = no_halo();
        for i in 0..SIDE * SIDE {
            halo[SIDE * SIDE + i] = STONE;
        }
        let m = mesh_shapes(&b, &halo, &registry()).unwrap();
        assert_eq!(m.indices[LAYER_OPAQUE as usize].len(), 5 * 6);
    }

    #[test]
    fn empty_model_is_an_error_not_silent_air() {
        // Id 2 exists in the table but has no quads and is not a cube: it must not vanish silently.
        let mut b = blocks();
        b[idx(1, 1, 1)] = 0;
        let mut reg = registry();
        reg.models[LEAVES as usize] = Model::default();
        b[idx(1, 1, 1)] = LEAVES;
        assert!(mesh_shapes(&b, &no_halo(), &reg).is_err());
    }

    #[test]
    fn unknown_state_id_is_an_error_not_silent_air() {
        let mut b = blocks();
        b[idx(1, 1, 1)] = 99;
        assert!(mesh_shapes(&b, &no_halo(), &registry()).is_err());
    }

    #[test]
    fn air_and_invalid_sizes() {
        assert!(mesh(&blocks()).vertices.is_empty());
        assert!(mesh_shapes(&[], &no_halo(), &registry()).is_err());
        assert!(mesh_shapes(&blocks(), &[], &registry()).is_err());
    }

    #[test]
    fn mesh_byte_format_round_trips_with_tint() {
        let mut reg = registry();
        reg.models[5].quads[1].tint = 0x8080_8080;
        let mut b = blocks();
        b[idx(4, 4, 4)] = STONE;
        b[idx(5, 4, 4)] = LEAVES;
        b[idx(4, 5, 4)] = WATER_A;
        b[idx(4, 4, 5)] = GRASS;
        let m = mesh_shapes(&b, &no_halo(), &reg).unwrap();
        let bytes = to_bytes(&m);
        assert_eq!(bytes.len(), HEADER_BYTES + m.vertices.len() * VERTEX_BYTES + m.index_count() * 4);
        let back = from_bytes(&bytes).unwrap();
        assert_eq!(back.vertices, m.vertices);
        assert_eq!(back.indices, m.indices);
        assert!(back.vertices.iter().any(|v| v.tint == 0x8080_8080));
        assert!(from_bytes(&bytes[..bytes.len() - 1]).is_err());
    }

    #[test]
    fn registry_table_round_trips_and_rejects_bad_input() {
        let reg = registry();
        let bytes = encode_registry(&reg);
        assert_eq!(parse_registry(&bytes).unwrap(), reg);
        assert!(parse_registry(&bytes[..bytes.len() - 1]).is_err(), "truncated");
        let mut extra = bytes.clone();
        extra.push(0);
        assert!(parse_registry(&extra).is_err(), "trailing bytes");
        let mut bad_cull = reg.clone();
        bad_cull.models[1].quads[0].cull = 9;
        assert!(parse_registry(&encode_registry(&bad_cull)).is_err(), "cull out of range");
        let mut bad_layer = reg.clone();
        bad_layer.models[1].quads[0].layer = 7;
        assert!(parse_registry(&encode_registry(&bad_layer)).is_err(), "layer out of range");
    }
}
