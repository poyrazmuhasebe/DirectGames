//! Unpacks a .7z, also one that hides behind an installer's program.
use std::{fs, io::Cursor, path::{Component, Path}};

/// Takes what lies in `inside` and there begins with one of `only` into `to`, with its folders. Answers how many files there were.
pub fn unpack(file: &Path, inside: &str, only: &[&str], to: &Path) -> Result<usize, String> {
    let data = fs::read(file).map_err(|e| e.to_string())?;
    let start = starts(&data).ok_or("no archive in it")?;
    let mut count = 0;
    let mut archive = sevenz_rust2::ArchiveReader::new(Cursor::new(&data[start..]), sevenz_rust2::Password::empty()).map_err(|e| e.to_string())?;
    archive.for_each_entries(|entry, reader| {
        if entry.is_directory() { return Ok(true) }
        let name = entry.name().replace('\\', "/");
        // All of them lie in one stream, so the others are read past.
        let Some(name) = name.strip_prefix(inside).filter(|n| only.iter().any(|o| n.starts_with(o))) else { std::io::copy(reader, &mut std::io::sink())?; return Ok(true) };
        let at = Path::new(name);
        if !at.components().all(|c| matches!(c, Component::Normal(_))) { return Err(std::io::Error::other("unsafe path").into()) }
        let at = to.join(at);
        if let Some(d) = at.parent() { fs::create_dir_all(d)?; }
        std::io::copy(reader, &mut fs::File::create(at)?)?;
        count += 1;
        Ok(true)
    }).map_err(|e| e.to_string())?;
    Ok(count)
}

/// The mark stands in the program's own code, too; the archive's is followed by a version, 0.2 to 0.4.
fn starts(d: &[u8]) -> Option<usize> { d.windows(8).position(|w| w.starts_with(b"7z\xBC\xAF\x27\x1C\x00") && (2..=4).contains(&w[7])) }

#[no_mangle]
pub extern "system" fn Java_com_directgames_core_Seven_unpack<'a>(mut env: jni::JNIEnv<'a>, _: jni::objects::JClass<'a>, file: jni::objects::JString<'a>, inside: jni::objects::JString<'a>, only: jni::objects::JString<'a>, to: jni::objects::JString<'a>) -> jni::sys::jint {
    let mut read = |s: &jni::objects::JString| env.get_string(s).map(String::from).unwrap_or_default();
    let (file, inside, only, to) = (read(&file), read(&inside), read(&only), read(&to));
    let done = std::panic::catch_unwind(|| unpack(Path::new(&file), &inside, &only.lines().collect::<Vec<_>>(), Path::new(&to))).unwrap_or_else(|_| Err("a fault".into()));
    done.map_or_else(|w| { let _ = env.throw_new("java/io/IOException", w); -1 }, |n| n as i32)
}

#[cfg(test)]
mod tests {
    #[test]
    fn finds_archives_of_all_ages() {
        for minor in 2..=4u8 { let d = [b"MZ..7z\xBC\xAF\x27\x1C code ".as_slice(), b"7z\xBC\xAF\x27\x1C\x00", &[minor]].concat(); assert_eq!(super::starts(&d), Some(d.len() - 8)) }
        assert_eq!(super::starts(b"7z\xBC\xAF\x27\x1C\x01\x04"), None);
    }

    /// GAME=file.7z cargo test --lib seven -- --ignored takes_all
    #[test] #[ignore]
    fn takes_all_out() {
        let to = std::env::temp_dir().join(format!("seven-all-{}", std::process::id()));
        let n = super::unpack(std::path::Path::new(&std::env::var("GAME").unwrap()), "", &[""], &to).unwrap();
        for f in std::fs::read_dir(&to).unwrap() { let f = f.unwrap(); println!("{n}: {} {}", f.path().display(), f.metadata().unwrap().len()) }
        assert!(n > 0);
    }

    /// With NVIDIA's installer: PHYSX=file cargo test --lib seven -- --ignored
    #[test] #[ignore]
    fn takes_physx_out() {
        let to = std::env::temp_dir().join(format!("seven-{}", std::process::id()));
        let n = super::unpack(std::path::Path::new(&std::env::var("PHYSX").unwrap()), "PhysX/files/", &["Common/", "Engine/v"], &to).unwrap();
        println!("{n} files in {}", to.display());
        assert!(to.join("Engine/v2.8.1/PhysXCore.dll").metadata().unwrap().len() == 5_824_200);
    }
}
