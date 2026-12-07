fn main() {
    let instance = wgpu::Instance::default();
    let adapters = instance.enumerate_adapters(wgpu::Backends::all());
    for adapter in &adapters {
        let info = adapter.get_info();
        println!("{}: {:?}", info.name, info.backend);
    }
    if adapters.is_empty() {
        eprintln!("No compatible GPU adapter found");
        std::process::exit(1);
    }
}
