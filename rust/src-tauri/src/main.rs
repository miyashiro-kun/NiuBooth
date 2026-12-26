#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]
use base64::{engine::general_purpose::STANDARD, Engine};
use std::{collections::HashSet, fs, io::Read, path::PathBuf, thread, time::Duration};
use tauri::{AppHandle, Manager};

const DCC: &str = "http://localhost:5513/";

fn folder(app: &AppHandle, sub: &str) -> Result<PathBuf, String> {
    let p = app.path().picture_dir().map_err(|e| e.to_string())?.join("PhotoBooth").join(sub);
    fs::create_dir_all(&p).map_err(|e| e.to_string())?;
    Ok(p)
}
fn get(query: &[(&str, &str)], path: &str) -> Result<Vec<u8>, String> {
    let mut req = ureq::get(&format!("{DCC}{path}")).timeout(Duration::from_secs(20));
    for (k, v) in query { req = req.query(k, v); }
    let mut out = Vec::new();
    req.call().map_err(|e| e.to_string())?.into_reader().read_to_end(&mut out).map_err(|e| e.to_string())?;
    Ok(out)
}
fn url(data: &[u8]) -> String { format!("data:image/jpeg;base64,{}", STANDARD.encode(data)) }
fn jpgs(p: &PathBuf) -> HashSet<PathBuf> {
    fs::read_dir(p).into_iter().flatten().flatten().map(|e| e.path())
        .filter(|p| p.extension().map_or(false, |x| x.eq_ignore_ascii_case("jpg"))).collect()
}

#[tauri::command(async)]
fn dslr_start(app: AppHandle) -> Result<(), String> {
    let raw = folder(&app, "raw")?;
    get(&[("slc", "set"), ("param1", "session.folder"), ("param2", &raw.to_string_lossy())], "")?;
    get(&[("CMD", "LiveViewWnd_Show")], "")?;
    Ok(())
}
#[tauri::command(async)]
fn dslr_frame() -> Result<String, String> { Ok(url(&get(&[], "liveview.jpg")?)) }

#[tauri::command(async)]
fn dslr_capture(app: AppHandle) -> Result<String, String> {
    let raw = folder(&app, "raw")?;
    let before = jpgs(&raw);
    get(&[("slc", "capture"), ("param1", ""), ("param2", "")], "")?;
    for _ in 0..100 {
        thread::sleep(Duration::from_millis(200));
        if let Some(f) = jpgs(&raw).difference(&before).next() {
            thread::sleep(Duration::from_millis(800));
            let data = fs::read(f).map_err(|e| e.to_string())?;
            let _ = get(&[("CMD", "LiveViewWnd_Show")], "");
            return Ok(url(&data));
        }
    }
    Err("Foto tidak diterima dari kamera".into())
}
#[tauri::command(async)]
fn save(app: AppHandle, data: String) -> Result<String, String> {
    let bytes = STANDARD.decode(data.split(',').nth(1).ok_or("data kosong")?).map_err(|e| e.to_string())?;
    let stamp = std::time::UNIX_EPOCH.elapsed().map_err(|e| e.to_string())?.as_secs();
    let path = folder(&app, "")?.join(format!("booth_{stamp}.jpg"));
    fs::write(&path, bytes).map_err(|e| e.to_string())?;
    Ok(path.to_string_lossy().into_owned())
}
fn main() {
    tauri::Builder::default()
        .invoke_handler(tauri::generate_handler![dslr_start, dslr_frame, dslr_capture, save])
        .run(tauri::generate_context!())
        .expect("gagal menjalankan aplikasi");
}
