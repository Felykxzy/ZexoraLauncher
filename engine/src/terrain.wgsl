struct Scene { view_proj: mat4x4<f32>, origin: vec4<f32>, light: vec4<f32> };
@group(0) @binding(0) var<uniform> scene: Scene;
@group(0) @binding(1) var tiles: texture_2d_array<f32>;
@group(0) @binding(2) var tile_sampler: sampler;
struct Input { @location(0) position: vec3<f32>, @location(1) normal: vec3<f32>, @location(2) material: u32 };
struct Output { @builtin(position) clip: vec4<f32>, @location(0) uv: vec2<f32>, @location(1) normal: vec3<f32>, @location(2) @interpolate(flat) material: u32 };
@vertex fn vs_main(v: Input) -> Output {
 var o: Output;
 o.clip = scene.view_proj * vec4<f32>(v.position + scene.origin.xyz, 1.0);
 o.normal = v.normal;
 o.material = v.material;
 if abs(v.normal.x) > 0.5 { o.uv = v.position.zy; }
 else if abs(v.normal.y) > 0.5 { o.uv = v.position.xz; }
 else { o.uv = v.position.xy; }
 return o;
}
@fragment fn fs_main(v: Output) -> @location(0) vec4<f32> {
 let layer = i32(min(max(v.material, 1u)-1u, textureNumLayers(tiles)-1u));
 let texel = textureSample(tiles, tile_sampler, v.uv, layer);
 if texel.a < 0.5 { discard; }
 let illumination = clamp(scene.light.w + max(dot(normalize(v.normal), scene.light.xyz),0.0),0.0,1.0);
 return vec4<f32>(texel.rgb * illumination, 1.0);
}
