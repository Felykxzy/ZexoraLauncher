use crate::{greedy_mesh, Mesh, VOLUME};
use std::thread;
use std::sync::atomic::{AtomicUsize, Ordering};

pub const MAX_WORKERS: usize = 32;
pub fn recommended_workers() -> usize {
    thread::available_parallelism().map(|n| n.get()).unwrap_or(1)
        .saturating_sub(1).clamp(1, MAX_WORKERS)
}

/// Mesh opaque voxel sections concurrently, preserving input order.
/// The caller owns scheduling across batches; this function blocks until complete.
pub fn mesh_batch(chunks: &[&[u16]], workers: usize) -> Result<Vec<Mesh>, &'static str> {
    if chunks.iter().any(|c| c.len() != VOLUME) { return Err("invalid chunk size"); }
    if chunks.is_empty() { return Ok(Vec::new()); }
    let count = workers.clamp(1, MAX_WORKERS).min(chunks.len());
    if count == 1 { return chunks.iter().map(|c| greedy_mesh(c)).collect(); }
    let next = AtomicUsize::new(0);
    thread::scope(|scope| {
        let mut handles = Vec::with_capacity(count);
        for _ in 0..count {
            let next = &next;
            handles.push(scope.spawn(move || -> Result<Vec<(usize, Mesh)>, &'static str> {
                let mut results = Vec::new();
                loop {
                    let i = next.fetch_add(1, Ordering::Relaxed);
                    if i >= chunks.len() { break; }
                    results.push((i, greedy_mesh(chunks[i])?));
                }
                Ok(results)
            }));
        }
        let mut ordered: Vec<Option<Mesh>> = (0..chunks.len()).map(|_| None).collect();
        let mut failed = false;
        for handle in handles {
            match handle.join() {
                Ok(Ok(results)) => for (i, mesh) in results { ordered[i] = Some(mesh); },
                _ => failed = true,
            }
        }
        if failed { return Err("chunk worker failed"); }
        ordered.into_iter().map(|m| m.ok_or("missing mesh")).collect()
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn empty_batch() { assert!(mesh_batch(&[], 4).unwrap().is_empty()); }
    #[test] fn invalid_chunk() { assert!(mesh_batch(&[&[]], 4).is_err()); }
    #[test] fn worker_bounds() { assert!((1..=MAX_WORKERS).contains(&recommended_workers())); }
    #[test] fn parallel_matches_serial() {
        let empty = [0u16; VOLUME];
        let solid = [1u16; VOLUME];
        let mut mixed = [0u16; VOLUME];
        mixed[0] = 1; mixed[1] = 2;
        let chunks: [&[u16]; 4] = [&empty, &mixed, &solid, &empty];
        let serial = mesh_batch(&chunks, 1).unwrap();
        for workers in [0, 2, 4, usize::MAX] {
            let parallel = mesh_batch(&chunks, workers).unwrap();
            assert_eq!(serial.len(), parallel.len());
            for (a,b) in serial.iter().zip(&parallel) {
                assert_eq!(a.vertices,b.vertices);
                assert_eq!(a.indices,b.indices);
            }
        }
    }
}
