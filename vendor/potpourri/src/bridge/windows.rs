//! Dedicated or explicitly shared JVM sessions for interactive plugin windows.
use super::{HOST, libraries, string, worker_command};
use crate::contributions::{WindowSpec, inspect};
use anyhow::{Context, Result, bail, ensure};
use std::{
    io::{BufReader, Read, Write},
    path::Path,
    process::{Child, ChildStdin, Stdio},
    sync::mpsc::{self, Receiver},
    time::Duration,
};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ServiceRole {
    Refresh,
    Notice,
    ServerType,
    Add,
    Remove,
    Branch,
    Item,
    Empty,
    Error,
    Details,
}

#[derive(Clone, Debug, PartialEq)]
pub struct ServiceRow {
    pub role: ServiceRole,
    pub depth: u8,
    pub selected: bool,
    pub expanded: bool,
    pub index: Option<usize>,
    pub label: String,
}

#[derive(Clone, Debug, PartialEq)]
pub enum Control {
    Service(ServiceRow),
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
    id: u64,
    pid: u32,
    sender: mpsc::Sender<Request>,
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
            8..=17 => {
                use ServiceRole::*;
                let role = [
                    Refresh, Notice, ServerType, Add, Remove, Branch, Item, Empty, Error, Details,
                ][usize::from(kind[0] - 8)];
                let [depth, flags, ..] = *text.as_bytes() else {
                    bail!("Incomplete service row")
                };
                ensure!(depth <= 13 && flags <= 3, "Invalid service state");
                let action = matches!(role, Refresh | Add | Remove | Branch | Item).then(|| {
                    index += 1;
                    index - 1
                });
                Control::Service(ServiceRow {
                    role,
                    depth,
                    selected: flags & 1 != 0,
                    expanded: flags & 2 != 0,
                    index: action,
                    label: text[2..].to_owned(),
                })
            }
            _ => bail!("Unknown tool window control"),
        });
    }
}
const IDLE: Duration = Duration::from_secs(60);
static SHARED: std::sync::OnceLock<mpsc::Sender<Request>> = std::sync::OnceLock::new();
static NEXT: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(1);

struct Request {
    id: u64,
    event: i32,
    header: Vec<u8>,
    directory: Option<tempfile::TempDir>,
    reply: Option<mpsc::Sender<Result<(u32, Vec<Control>)>>>,
}
struct Worker {
    child: Child,
    input: ChildStdin,
    response: Receiver<Result<Vec<u8>>>,
    _directory: tempfile::TempDir,
    sessions: std::collections::HashMap<u64, tempfile::TempDir>,
}

fn window_command() -> std::process::Command {
    #[cfg(target_os = "macos")]
    if let Some(home) = std::env::var_os("HOME") {
        let runtime = Path::new(&home)
            .join("Library/Application Support/Jzedi/runtimes/openj9-25/Contents/Home");
        let java = runtime.join("bin/java");
        if java.is_file() {
            let mut command = std::process::Command::new(java);
            command
                .env("JAVA_HOME", runtime)
                .args([
                    "-Xms4m",
                    "-Xmx48m",
                    "-Xss512k",
                    "-XX:ActiveProcessorCount=2",
                    "-Xquickstart",
                ])
                .env_remove("JAVA_TOOL_OPTIONS")
                .env_remove("_JAVA_OPTIONS")
                .env_remove("JDK_JAVA_OPTIONS")
                .env_remove("IBM_JAVA_OPTIONS")
                .env_remove("OPENJ9_JAVA_OPTIONS");
            return command;
        }
    }
    worker_command()
}
fn read_frame(reader: &mut impl Read) -> Result<Vec<u8>> {
    let mut length = [0; 4];
    reader
        .read_exact(&mut length)
        .context("Java window process stopped")?;
    let size = u32::from_be_bytes(length) as usize;
    ensure!(size <= 270_000, "Oversized window frame");
    let mut bytes = vec![0; size];
    reader.read_exact(&mut bytes)?;
    Ok(bytes)
}
impl Worker {
    fn start() -> Result<Self> {
        let directory = tempfile::tempdir()?;
        std::fs::write(directory.path().join("host.jar"), HOST)?;
        let mut classpath = vec![directory.path().join("host.jar")];
        #[cfg(target_os = "macos")]
        if let Some(home) = std::env::var_os("HOME") {
            use sha2::{Digest, Sha256};
            let root = Path::new(&home).join("Library/Application Support/Jzedi/runtimes/kotlin");
            for (file, digest) in [
                (
                    "slf4j-api-2.0.17.jar",
                    "7b751d952061954d5abfed7181c1f645d336091b679891591d63329c622eb832",
                ),
                (
                    "kotlin-stdlib-2.4.21.jar",
                    "bd8250210584cb659847dce9cda660f8e9906e5def7fbebcea93dc6dcb6a88a3",
                ),
                (
                    "kotlinx-coroutines-core-jvm-1.11.0.jar",
                    "d1d75aa01dffbb4d1c520e67e4c4e7f5f6174718e7cb4632412503f2f0e604fa",
                ),
            ] {
                let path = root.join(file);
                if !path.is_file() {
                    continue;
                }
                let mut data = Vec::new();
                std::fs::File::open(&path)?
                    .take(4 * 1024 * 1024)
                    .read_to_end(&mut data)?;
                ensure!(
                    format!("{:x}", Sha256::digest(&data)) == digest,
                    "Invalid plugin runtime library: {file}"
                );
                let copy = directory.path().join(file);
                std::fs::write(&copy, data)?;
                classpath.push(copy);
            }
        }
        let mut child = window_command()
            .current_dir(directory.path())
            .args(["-Djava.awt.headless=true", "-cp"])
            .arg(std::env::join_paths(classpath)?)
            .arg("potpourri.WindowPool")
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .spawn()
            .context("Start Java window process")?;
        let input = child.stdin.take().context("Missing JVM input")?;
        let mut reader = BufReader::new(child.stdout.take().context("Missing JVM output")?);
        let (send, response) = mpsc::sync_channel(1);
        std::thread::spawn(move || {
            loop {
                let frame = read_frame(&mut reader);
                let stop = frame.is_err();
                if send.send(frame).is_err() || stop {
                    break;
                }
            }
        });
        Ok(Self {
            child,
            input,
            response,
            _directory: directory,
            sessions: Default::default(),
        })
    }
    fn exchange(&mut self, req: &Request) -> Result<Vec<u8>> {
        self.input.write_all(&req.id.to_be_bytes())?;
        self.input.write_all(&req.event.to_be_bytes())?;
        self.input.write_all(&req.header)?;
        self.input.flush()?;
        self.response
            .recv_timeout(Duration::from_secs(10))
            .context("Tool window did not respond within 10 seconds")?
    }
}
impl Drop for Worker {
    fn drop(&mut self) {
        let _ = self.child.kill();
        let _ = self.child.wait();
    }
}

fn pool(idle: Duration) -> mpsc::Sender<Request> {
    let (sender, commands) = mpsc::channel::<Request>();
    std::thread::spawn(move || {
        let mut worker: Option<Worker> = None;
        loop {
            let mut request = if worker.as_ref().is_some_and(|w| w.sessions.is_empty()) {
                match commands.recv_timeout(idle) {
                    Ok(req) => req,
                    Err(mpsc::RecvTimeoutError::Timeout) => {
                        worker = None;
                        continue;
                    }
                    Err(_) => break,
                }
            } else {
                let Ok(req) = commands.recv() else { break };
                req
            };
            let result = (|| -> Result<(u32, Vec<Control>)> {
                if request.event == -1 && worker.is_none() {
                    worker = Some(Worker::start()?)
                }
                let current = worker
                    .as_mut()
                    .context("Window session ended. Reopen the plugin.")?;
                ensure!(
                    request.event == -1 || current.sessions.contains_key(&request.id),
                    "Window session ended. Reopen the plugin."
                );
                let frame = match current.exchange(&request) {
                    Ok(frame) => frame,
                    Err(error) => {
                        worker = None;
                        return Err(error);
                    }
                };
                if request.event == -2 {
                    current.sessions.remove(&request.id);
                    return Ok((current.child.id(), vec![]));
                }
                let controls = receive(&mut frame.as_slice())?;
                if let Some(dir) = request.directory.take() {
                    current.sessions.insert(request.id, dir);
                }
                Ok((current.child.id(), controls))
            })();
            if let Some(reply) = request.reply {
                let _ = reply.send(result);
            }
        }
    });
    sender
}
impl Session {
    /// Start a dedicated JVM. The host must obtain consent for this archive.
    pub fn open(path: &Path, spec: &WindowSpec, project: &str) -> Result<Self> {
        Self::start(path, spec, project, pool(Duration::ZERO))
    }
    /// Reuse a process across explicitly trusted windows. Class loaders are not a sandbox.
    pub fn open_shared(path: &Path, spec: &WindowSpec, project: &str) -> Result<Self> {
        Self::start(
            path,
            spec,
            project,
            SHARED.get_or_init(|| pool(IDLE)).clone(),
        )
    }
    fn start(
        path: &Path,
        spec: &WindowSpec,
        project: &str,
        sender: mpsc::Sender<Request>,
    ) -> Result<Self> {
        ensure!(!HOST.is_empty(), "Rebuild with JDK 17+");
        ensure!(
            project.len() < 4096
                && !spec.factory.is_empty()
                && inspect(path)?.windows.contains(spec),
            "Missing window factory"
        );
        let directory = tempfile::tempdir()?;
        let mut header = vec![];
        string(&mut header, &spec.factory);
        string(&mut header, project);
        string(&mut header, &spec.id);
        for group in [&spec.services, &spec.servers] {
            header.extend((group.len() as u32).to_be_bytes());
            for provider in group {
                string(&mut header, provider);
            }
        }
        header.extend((spec.extensions.len() as u32).to_be_bytes());
        for (key, class) in &spec.extensions {
            string(&mut header, key);
            string(&mut header, class);
        }
        let jars = libraries(Some(path))?;
        ensure!(!jars.is_empty(), "No plugin libraries");
        header.extend((jars.len() as u32).to_be_bytes());
        for (i, bytes) in jars.into_iter().enumerate() {
            let name = directory.path().join(format!("plugin-{i}.jar"));
            std::fs::write(&name, bytes)?;
            string(&mut header, name.to_str().context("Invalid plugin path")?);
        }
        let mut session = Self {
            sender,
            id: NEXT.fetch_add(1, std::sync::atomic::Ordering::Relaxed),
            pid: 0,
            controls: vec![],
        };
        session.exchange(-1, header, Some(directory))?;
        Ok(session)
    }
    pub fn process_id(&self) -> u32 {
        self.pid
    }
    fn exchange(
        &mut self,
        event: i32,
        header: Vec<u8>,
        directory: Option<tempfile::TempDir>,
    ) -> Result<()> {
        let (reply, response) = mpsc::channel();
        self.sender
            .send(Request {
                id: self.id,
                event,
                header,
                directory,
                reply: Some(reply),
            })
            .map_err(|_| anyhow::anyhow!("Window manager stopped"))?;
        let (pid, controls) = response.recv().context("Window manager stopped")??;
        self.pid = pid;
        self.controls = controls;
        Ok(())
    }
    pub fn service_action(&mut self, index: usize, activate: bool) -> Result<()> {
        ensure!(
            self.controls
                .iter()
                .any(|c| matches!(c, Control::Service(ServiceRow {
            index: Some(i), role: ServiceRole::Branch | ServiceRole::Item, ..
        }) if *i == index)),
            "Unavailable service"
        );
        // Frames contain at most 512 controls. The next two ranges select and activate nodes.
        self.exchange(
            index as i32 + if activate { 1024 } else { 512 },
            vec![],
            None,
        )
    }

    pub fn click(&mut self, index: usize) -> Result<()> {
        ensure!(
            self.controls
                .iter()
                .any(|c| matches!(c,Control::Button{index:i,enabled:true,..} | Control::Service(ServiceRow {index:Some(i),..}) if *i==index)),
            "Unavailable button"
        );
        self.exchange(index as i32, vec![], None)
    }
}
impl Drop for Session {
    fn drop(&mut self) {
        let _ = self.sender.send(Request {
            id: self.id,
            event: -2,
            header: vec![],
            directory: None,
            reply: None,
        });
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
    fn rejects_oversized_pool_frame() {
        assert!(read_frame(&mut u32::MAX.to_be_bytes().as_slice()).is_err());
    }
    #[test]
    #[ignore = "Runs two windows and checks worker reuse and eviction"]
    fn shared_windows() -> Result<()> {
        let mut file = tempfile::NamedTempFile::new()?;
        file.write_all(super::super::DEMO)?;
        let spec = &inspect(file.path())?.windows[0];
        let tx = pool(Duration::from_millis(300));
        let launch = |name| Session::start(file.path(), spec, name, tx.clone());
        let mut a = launch("A")?;
        let mut b = launch("B")?;
        let pid = a.process_id();
        assert_eq!(pid, b.process_id());
        a.click(0)?;
        a.click(0)?;
        b.click(0)?;
        assert_eq!(a.controls[1], Control::Label("Count 2".into()));
        assert_eq!(b.controls[1], Control::Label("Count 1".into()));
        drop(a);
        std::thread::sleep(Duration::from_millis(500));
        b.click(0)?;
        assert_eq!(b.controls[1], Control::Label("Count 2".into()));
        drop(b);
        let c = launch("C")?;
        assert_eq!(pid, c.process_id());
        assert_eq!(c.controls[1], Control::Label("Count 0".into()));
        drop(c);
        std::thread::sleep(Duration::from_millis(650));
        let d = launch("D")?;
        assert_ne!(pid, d.process_id());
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
