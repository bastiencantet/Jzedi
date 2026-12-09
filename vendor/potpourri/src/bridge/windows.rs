//! A tool window owns one bounded JVM until the editor closes its panel.
use super::{HOST, OPTIONS, libraries, string};
use crate::contributions::{WindowSpec, inspect};
use anyhow::{Context, Result, bail, ensure};
use std::{
    io::{BufReader, Read, Write},
    path::Path,
    process::{Child, ChildStdin, Command, Stdio},
    sync::mpsc::{self, Receiver},
    time::Duration,
};

#[derive(Debug, PartialEq)]
pub enum Control {
    Tab(String),
    Label(String),
    Item(String),
    Separator,
    Button {
        index: usize,
        label: String,
        enabled: bool,
    },
    Unsupported(String),
}
pub struct Session {
    child: Child,
    input: ChildStdin,
    response: Receiver<Result<Vec<Control>>>,
    _directory: tempfile::TempDir,
    pub controls: Vec<Control>,
}
fn receive(reader: &mut impl Read) -> Result<Vec<Control>> {
    let mut items = Vec::new();
    let mut remaining = 262144;
    let mut index = 0;
    loop {
        let mut kind = [0];
        reader
            .read_exact(&mut kind)
            .context("Java tool window closed")?;
        if kind[0] == 255 {
            ensure!(!items.is_empty(), "Empty window");
            return Ok(items);
        }
        let mut size = [0; 4];
        reader.read_exact(&mut size)?;
        let size = u32::from_be_bytes(size) as usize;
        ensure!(
            items.len() < 512 && size <= remaining,
            "Invalid tool window frame"
        );
        remaining -= size;
        let mut bytes = vec![0; size];
        reader.read_exact(&mut bytes)?;
        let text = String::from_utf8(bytes)?;
        items.push(match kind[0] {
            0 => Control::Tab(text),
            1 => Control::Label(text),
            2 => Control::Item(text),
            3 => Control::Separator,
            4 => bail!("Tool window unavailable: {text}"),
            5 | 6 => {
                index += 1;
                Control::Button {
                    index: index - 1,
                    label: text,
                    enabled: kind[0] == 5,
                }
            }
            7 => Control::Unsupported(text),
            _ => bail!("Unknown tool window control"),
        });
    }
}
impl Session {
    /// Runs unsandboxed Java code. The host must obtain consent for this archive.
    pub fn open(path: &Path, spec: &WindowSpec, project: &str) -> Result<Self> {
        ensure!(!HOST.is_empty(), "Rebuild with JDK 17+");
        ensure!(
            project.len() < 4096
                && !spec.factory.is_empty()
                && inspect(path)?.windows.contains(spec),
            "Missing window factory"
        );
        let directory = tempfile::tempdir()?;
        let root = directory.path();
        std::fs::write(root.join("host.jar"), HOST)?;
        let mut paths = vec!["host.jar".to_string()];
        for (i, bytes) in libraries(Some(path))?.into_iter().enumerate() {
            let name = format!("plugin-{i}.jar");
            std::fs::write(root.join(&name), bytes)?;
            paths.push(name);
        }
        let mut child = Command::new(if cfg!(target_os = "macos") {
            "/usr/bin/java"
        } else {
            "java"
        })
        .current_dir(root)
        .args(OPTIONS)
        .args(["-Djava.awt.headless=true", "-cp"])
        .arg(std::env::join_paths(paths)?)
        .arg("potpourri.WindowHost")
        .arg(&spec.factory)
        .env_remove("JAVA_TOOL_OPTIONS")
        .env_remove("_JAVA_OPTIONS")
        .env_remove("JDK_JAVA_OPTIONS")
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::null())
        .spawn()
        .context("Install Java 17 or newer")?;
        let input = child.stdin.take().context("Missing JVM input")?;
        let mut reader = BufReader::new(child.stdout.take().context("Missing JVM output")?);
        let (send, response) = mpsc::sync_channel(1);
        std::thread::spawn(move || {
            loop {
                let frame = receive(&mut reader);
                let stop = frame.is_err();
                if send.send(frame).is_err() || stop {
                    break;
                }
            }
        });
        let mut session = Self {
            child,
            input,
            response,
            _directory: directory,
            controls: vec![],
        };
        let mut header = Vec::new();
        string(&mut header, project);
        string(&mut header, &spec.id);
        session.exchange(&header)?;
        Ok(session)
    }
    fn exchange(&mut self, bytes: &[u8]) -> Result<()> {
        self.input.write_all(bytes)?;
        self.input.flush()?;
        self.controls = self
            .response
            .recv_timeout(Duration::from_secs(10))
            .context("Tool window did not respond within 10 seconds")??;
        Ok(())
    }
    pub fn click(&mut self, index: usize) -> Result<()> {
        ensure!(
            self.controls
                .iter()
                .any(|c| matches!(c,Control::Button{index:i,enabled:true,..} if *i==index)),
            "Unavailable button"
        );
        self.exchange(&(index as u32).to_be_bytes())
    }
}
impl Drop for Session {
    fn drop(&mut self) {
        let _ = self.child.kill();
        let _ = self.child.wait();
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    #[ignore = "Runs the bundled Java fixture"]
    fn stateful_window() -> Result<()> {
        let mut file = tempfile::NamedTempFile::new()?;
        file.write_all(super::super::DEMO)?;
        let spec = &inspect(file.path())?.windows[0];
        let mut s = Session::open(file.path(), spec, "Example")?;
        assert_eq!(s.controls[0], Control::Tab("Example".into()));
        assert_eq!(s.controls[4], Control::Tab("About".into()));
        assert!(
            matches!(&s.controls[5],Control::Label(text) if text.starts_with("Java callbacks"))
        );
        assert!(s.click(1).is_err());
        assert!(s.click(99).is_err());
        s.click(0)?;
        s.click(0)?;
        assert_eq!(s.controls[1], Control::Label("Count 2".into()));
        s.click(1)?;
        assert_eq!(s.controls[1], Control::Label("Count 0".into()));
        assert!(s.click(1).is_err());
        Ok(())
    }
    #[test]
    fn rejects_invalid_frames() {
        for data in [
            vec![255],
            vec![0, 255, 255, 255, 255],
            vec![8, 0, 0, 0, 0],
            vec![1, 0, 0, 0, 1],
        ] {
            assert!(receive(&mut data.as_slice()).is_err())
        }
    }
}
