//! Offline-generated public class routes. No plugin IDs, class loading or network access.
use std::collections::{BTreeSet, HashMap};
use std::io::Read;
use std::path::PathBuf;
use std::sync::OnceLock;

const ROUTES: &str = include_str!("../library_routes.tsv");
const MAX_CLASSES: usize = 12000;
const MAX_BYTES: usize = 32 * 1024 * 1024;

#[derive(Default)]
struct Routes {
    classes: HashMap<&'static [u8], &'static str>,
    packages: HashMap<&'static str, Vec<&'static str>>,
}

fn routes() -> &'static Routes {
    static TABLE: OnceLock<Routes> = OnceLock::new();
    TABLE.get_or_init(|| {
        let mut table = Routes::default();
        for row in ROUTES.lines() {
            let mut fields = row.split('\t');
            let (Some(kind), Some(name), Some(group)) =
                (fields.next(), fields.next(), fields.next())
            else {
                continue;
            };
            if !group.starts_with("intellij.libraries.") {
                continue;
            }
            match kind {
                "class" => {
                    table.classes.insert(name.as_bytes(), group);
                }
                "package" => table.packages.entry(name).or_default().push(group),
                _ => {}
            }
        }
        table
    })
}

fn word(bytes: &mut &[u8]) -> Option<usize> {
    let (value, rest) = bytes.split_first_chunk::<2>()?;
    *bytes = rest;
    Some(u16::from_be_bytes(*value) as usize)
}

// Follow class and descriptor indices. A matching string literal is not a reference.
fn descriptor(mut value: &[u8], groups: &mut BTreeSet<&'static str>) {
    while let Some(start) = value.iter().position(|&b| b == b'L') {
        value = &value[start + 1..];
        let Some(end) = value.iter().position(|&b| b == b';') else {
            break;
        };
        if let Some(&group) = routes().classes.get(&value[..end]) {
            groups.insert(group);
        }
        value = &value[end + 1..];
    }
}

fn references(bytes: &[u8], requested: &mut BTreeSet<&'static str>) -> Option<()> {
    if !bytes.starts_with(&[0xca, 0xfe, 0xba, 0xbe]) {
        return None;
    }
    let mut data = bytes.get(8..)?;
    let count = word(&mut data)?;
    if count > data.len() / 3 + 1 {
        return None;
    }
    // Index directly by constant pool slot. Inspect each referenced string at most once.
    let mut pool = vec![(&[][..], 0u8); count];
    let mut index = 1;
    while index < count {
        let (&tag, rest) = data.split_first()?;
        data = rest;
        let size = match tag {
            1 => {
                let length = word(&mut data)?;
                pool[index].0 = data.get(..length)?;
                length
            }
            7 => {
                pool.get_mut(word(&mut data)?)?.1 |= 1;
                0
            }
            12 | 16 => {
                if tag == 12 {
                    word(&mut data)?;
                }
                pool.get_mut(word(&mut data)?)?.1 |= 2;
                0
            }
            8 | 19 | 20 => 2,
            3 | 4 | 9..=11 | 17 | 18 => 4,
            5 | 6 => {
                index += 1;
                8
            }
            15 => 3,
            _ => return None,
        };
        data = data.get(size..)?;
        index += 1;
    }
    {
        data = data.get(6..)?;
        let interfaces = word(&mut data)?;
        data = data.get(2 * interfaces..)?;
        for _ in 0..2 {
            for _ in 0..word(&mut data)? {
                data = data.get(4..)?;
                pool.get_mut(word(&mut data)?)?.1 |= 2;
                for _ in 0..word(&mut data)? {
                    word(&mut data)?;
                    let (length, rest) = data.split_first_chunk::<4>()?;
                    data = rest.get(u32::from_be_bytes(*length) as usize..)?;
                }
            }
        }
    }
    for (value, usage) in pool {
        if usage & 1 != 0 {
            if value.starts_with(b"[") {
                descriptor(value, requested);
            } else if let Some(&group) = routes().classes.get(value) {
                requested.insert(group);
            }
        }
        if usage & 2 != 0 {
            descriptor(value, requested);
        }
    }
    Some(())
}

type Groups = BTreeSet<&'static str>;

// A distribution may be staged under a different temporary name for every action.
// Cache only the decision. Recheck the catalog files and their pins on every launch.
pub(super) fn detect(jars: &[PathBuf]) -> Option<Groups> {
    use sha2::{Digest, Sha256};
    use std::sync::Mutex;
    static CACHE: OnceLock<Mutex<HashMap<[u8; 32], Groups>>> = OnceLock::new();
    let cache = CACHE.get_or_init(Default::default);
    // ZIP listings may be unordered. Inspect smaller modules first so that a
    // large implementation JAR cannot starve them. Never reorder the classpath.
    let mut inputs = Vec::with_capacity(jars.len());
    for path in jars {
        let mut file = std::fs::File::open(path).ok()?;
        let mut digest = Sha256::new();
        let size = std::io::copy(&mut file, &mut digest).ok()?;
        inputs.push((size, digest.finalize(), path));
    }
    inputs.sort_unstable();
    let mut hash = Sha256::new();
    for (_, digest, _) in &inputs {
        hash.update(digest);
    }
    let key: [u8; 32] = hash.finalize().into();
    if let Some(groups) = cache.lock().ok()?.get(&key).cloned() {
        return Some(groups);
    }
    let groups = scan(inputs.into_iter().map(|(_, _, path)| path))?;
    let mut cache = cache.lock().ok()?;
    if cache.len() >= 128 {
        cache.clear();
    }
    cache.insert(key, groups.clone());
    Some(groups)
}

fn scan<'a>(jars: impl Iterator<Item = &'a PathBuf>) -> Option<Groups> {
    let mut blocked = BTreeSet::new();
    let mut requested = BTreeSet::new();
    let mut budget = MAX_BYTES;
    let mut remaining = MAX_CLASSES;
    let mut buffer = Vec::new();
    for path in jars {
        let mut jar = zip::ZipArchive::new(std::fs::File::open(path).ok()?).ok()?;
        if jar.len() > 50000 {
            return None;
        }
        // Check the whole distribution for collisions even after the read budget is exhausted.
        for name in jar.file_names().filter(|n| n.ends_with(".class")) {
            let name = name
                .strip_prefix("META-INF/versions/")
                .and_then(|s| s.split_once('/'))
                .map_or(name, |(_, n)| n);
            if let Some((package, _)) = name.rsplit_once('/')
                && let Some(groups) = routes().packages.get(package)
            {
                blocked.extend(groups.iter().copied());
            }
        }
        for index in 0..jar.len() {
            if remaining == 0 || budget == 0 {
                break;
            }
            let entry = jar.by_index(index).ok()?;
            if !entry.name().ends_with(".class") || entry.name().starts_with("META-INF/") {
                continue;
            }
            remaining -= 1;
            if entry.size() > budget.min(1024 * 1024) as u64 {
                continue;
            }
            buffer.clear();
            entry
                .take(budget.min(1024 * 1024) as u64 + 1)
                .read_to_end(&mut buffer)
                .ok()?;
            budget = budget.checked_sub(buffer.len())?;
            references(&buffer, &mut requested);
        }
    }
    requested.retain(|group| !blocked.contains(group));
    Some(requested)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn method_type_routes_do_not_match_unreferenced_utf8() {
        let value = b"([Lorg/jsoup/Jsoup;)Lone/util/streamex/StreamEx;";
        for tag in [16, 8] {
            let mut bytes = vec![
                0xca,
                0xfe,
                0xba,
                0xbe,
                0,
                0,
                0,
                61,
                0,
                3,
                tag,
                0,
                2,
                1,
                0,
                value.len() as u8,
            ];
            bytes.extend(value);
            bytes.extend([0; 14]);
            let mut groups = Groups::new();
            references(&bytes, &mut groups).unwrap();
            assert_eq!(groups.len(), if tag == 16 { 2 } else { 0 });
            assert!(references(&bytes[..bytes.len() - 6], &mut Groups::new()).is_none());
        }
    }
}
