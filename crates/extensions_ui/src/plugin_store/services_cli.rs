use std::{
    io::Read,
    path::PathBuf,
    process::{Command, Stdio},
    thread,
    time::{Duration, Instant},
};

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Service {
    Docker,
    Kubernetes,
}

impl Service {
    pub fn from_id(id: usize) -> Option<Self> {
        match id {
            7724 => Some(Self::Docker),
            10485 => Some(Self::Kubernetes),
            _ => None,
        }
    }
    pub fn name(self) -> &'static str {
        match self {
            Self::Docker => "Docker",
            Self::Kubernetes => "Kubernetes",
        }
    }
    pub fn tabs(self) -> &'static [&'static str] {
        match self {
            Self::Docker => &["Containers", "Images", "Volumes", "Networks", "Compose"],
            Self::Kubernetes => &[
                "Pods",
                "Deployments",
                "Services",
                "StatefulSets",
                "Namespaces",
                "Contexts",
            ],
        }
    }
    fn binary(self) -> &'static str {
        match self {
            Self::Docker => "docker",
            Self::Kubernetes => "kubectl",
        }
    }
    fn run(self, args: &[&str], logs: bool) -> Result<String, String> {
        let tool = self.binary();
        let executable = ["/opt/homebrew/bin", "/usr/local/bin", "/usr/bin"]
            .iter()
            .map(|dir| PathBuf::from(dir).join(tool))
            .find(|p| p.is_file())
            .unwrap_or_else(|| tool.into());
        let mut command = Command::new(executable);
        command
            .args(args)
            .current_dir(std::env::temp_dir())
            .stdin(Stdio::null())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped());
        let mut child = command
            .spawn()
            .map_err(|e| format!("Cannot start {tool}: {e}"))?;
        let read = |mut pipe: Box<dyn Read + Send>| {
            thread::spawn(move || {
                let mut data = Vec::new();
                pipe.by_ref()
                    .take(1024 * 1024 + 1)
                    .read_to_end(&mut data)
                    .map(|_| data)
            })
        };
        let stdout = read(Box::new(child.stdout.take().unwrap()));
        let stderr = read(Box::new(child.stderr.take().unwrap()));
        let start = Instant::now();
        let status = loop {
            if let Some(status) = child.try_wait().map_err(|e| e.to_string())? {
                break status;
            }
            if start.elapsed() > Duration::from_secs(15) {
                let _ = child.kill();
                let _ = child.wait();
                return Err(format!("{tool} timed out. Check the active context."));
            }
            thread::sleep(Duration::from_millis(30));
        };
        let collect =
            |handle: thread::JoinHandle<std::io::Result<Vec<u8>>>| -> Result<String, String> {
                let data = handle
                    .join()
                    .map_err(|_| "Output reader failed")?
                    .map_err(|e| e.to_string())?;
                if data.len() > 1024 * 1024 {
                    return Err("Response exceeds 1 MiB. Narrow the active context.".into());
                }
                Ok(String::from_utf8_lossy(&data).trim().to_owned())
            };
        let mut out = collect(stdout)?;
        let err = collect(stderr)?;
        if !status.success() {
            return Err(format!(
                "{tool} {status} — {}",
                err.chars().take(400).collect::<String>()
            ));
        }
        if logs && self == Self::Docker && !err.is_empty() {
            out.push('\n');
            out.push_str(&err)
        }
        Ok(out)
    }
    pub fn connect(self) -> Result<Target, String> {
        let context = self.run(
            if self == Self::Docker {
                &["context", "show"]
            } else {
                &["config", "current-context"]
            },
            false,
        )?;
        if context.is_empty() || context.contains('\n') {
            return Err("No active context".into());
        }
        let mut namespace = String::new();
        if self == Self::Kubernetes {
            namespace = self.run(
                &[
                    "--context",
                    &context,
                    "config",
                    "view",
                    "--minify",
                    "-o",
                    "jsonpath={.contexts[0].context.namespace}",
                ],
                false,
            )?;
            if namespace.is_empty() {
                namespace = "default".into()
            }
        }
        Ok(Target {
            service: self,
            context,
            namespace,
        })
    }
}
#[derive(Clone, Debug)]
pub struct Target {
    pub service: Service,
    pub context: String,
    pub namespace: String,
}
impl Target {
    fn args<'a>(&'a self, tab: usize, log: Option<&'a str>) -> Result<Vec<&'a str>, String> {
        if self.service == Service::Kubernetes && tab == 5 && log.is_none() {
            return Ok(vec!["config", "get-contexts", "-o", "name"]);
        }
        if self.service == Service::Kubernetes && tab == 4 && log.is_none() {
            return Ok(vec![
                "--context",
                &self.context,
                "--request-timeout=12s",
                "get",
                "namespaces",
                "-o",
                "custom-columns=NAME:.metadata.name",
                "--no-headers",
            ]);
        }
        let mut args = vec!["--context", self.context.as_str()];
        if self.service == Service::Kubernetes {
            args.extend(["--namespace", &self.namespace, "--request-timeout=12s"])
        }
        if let Some(id) = log {
            if tab != 0 || !valid_id(id) {
                return Err("Invalid resource".into());
            }
            args.extend(["logs", "--tail=100"]);
            if self.service == Service::Kubernetes {
                args.extend(["--all-containers=true", "--prefix=true"])
            }
            args.push(id);
        } else if self.service == Service::Docker {
            args.extend(match tab {
                0 => vec![
                    "ps",
                    "-a",
                    "--format",
                    "{{.ID}}\t{{.Names}}\t{{.Status}}\t{{.Image}}",
                ],
                1 => vec![
                    "image",
                    "ls",
                    "--format",
                    "{{.Repository}}:{{.Tag}}\t{{.Size}}\t{{.ID}}",
                ],
                2 => vec!["volume", "ls", "--format", "{{.Name}}\t{{.Driver}}"],
                3 => vec![
                    "network",
                    "ls",
                    "--format",
                    "{{.Name}}\t{{.Driver}}\t{{.Scope}}",
                ],
                4 => vec!["compose", "ls", "--all"],
                _ => return Err("Unknown Docker view".into()),
            });
        } else {
            let kind = *["pods", "deployments", "services", "statefulsets"]
                .get(tab)
                .ok_or("Unknown Kubernetes view")?;
            args.extend(["get", kind, "--no-headers"]);
        }
        Ok(args)
    }
    pub fn container_args<'a>(&'a self, action: &str, id: &'a str) -> Result<Vec<&'a str>, String> {
        if self.service != Service::Docker || !container_id(id) {
            return Err("Invalid Docker container".into());
        }
        let op = match action {
            "Docker.RemoteServers.StartContainer" => "start",
            "Docker.RemoteServers.StopContainer" => "stop",
            "Docker.RemoteServers.RestartContainer" => "restart",
            _ => return Err("Unsupported container action".into()),
        };
        Ok(vec!["--context", &self.context, op, id])
    }
    pub fn change_container(&self, action: &str, id: &str) -> Result<String, String> {
        self.service.run(&self.container_args(action, id)?, false)?;
        self.query(0, None)
    }
    pub fn terminal(&self, id: &str, port: Option<&str>) -> Result<(String, Vec<String>), String> {
        if !valid_id(id) || !valid_id(&self.context) {
            return Err("Unsupported terminal resource or context name".into());
        }
        let mut args = vec!["--context", &self.context];
        let mapping;
        match self.service {
            Service::Docker if container_id(id) && port.is_none() => {
                args.extend(["exec", "-it", id, "sh"])
            }
            Service::Kubernetes if valid_id(&self.namespace) => {
                args.extend(["--namespace", &self.namespace]);
                if let Some(value) = port {
                    let (local, remote) = value
                        .trim()
                        .split_once(':')
                        .ok_or("Enter local:remote ports")?;
                    let parse = |s: &str| {
                        s.parse::<u16>()
                            .ok()
                            .filter(|n| *n > 0)
                            .ok_or("Use ports from 1 to 65535")
                    };
                    mapping = format!("{}:{}", parse(local)?, parse(remote)?);
                    args.extend(["port-forward", "--address=127.0.0.1", id, &mapping]);
                } else {
                    args.extend(["exec", "-it", id, "--", "sh"])
                }
            }
            _ => return Err("Invalid terminal target".into()),
        }
        Ok((
            self.service.binary().to_owned(),
            args.into_iter().map(String::from).collect(),
        ))
    }
    pub fn query(&self, tab: usize, log: Option<&str>) -> Result<String, String> {
        let text = self.service.run(&self.args(tab, log)?, log.is_some())?;
        if tab == 4 && self.service == Service::Docker {
            return Ok(text.lines().skip(1).collect::<Vec<_>>().join("\n"));
        }
        Ok(text)
    }
}
fn container_id(id: &str) -> bool {
    matches!(id.len(), 12 | 64) && id.bytes().all(|c| c.is_ascii_hexdigit())
}
fn valid_id(id: &str) -> bool {
    id.as_bytes().first().is_some_and(u8::is_ascii_alphanumeric)
        && id
            .bytes()
            .all(|c| c.is_ascii_alphanumeric() || matches!(c, b'.' | b'-' | b'_'))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn native_operations() {
        let mut t = Target {
            service: Service::Docker,
            context: "local".into(),
            namespace: "demo".into(),
        };
        let id = "abcdef123456";
        for (action, verb) in [
            ("Docker.RemoteServers.StartContainer", "start"),
            ("Docker.RemoteServers.StopContainer", "stop"),
            ("Docker.RemoteServers.RestartContainer", "restart"),
        ] {
            assert_eq!(
                t.container_args(action, id).unwrap(),
                ["--context", "local", verb, id]
            );
        }
        assert!(t.container_args("delete", id).is_err());
        assert!(
            t.container_args("Docker.RemoteServers.StopContainer", "-a")
                .is_err()
        );
        assert!(t.terminal(id, None).unwrap().1.ends_with(&["sh".into()]));
        assert!(
            t.args(4, None)
                .unwrap()
                .ends_with(&["compose", "ls", "--all"])
        );
        t.service = Service::Kubernetes;
        assert_eq!(
            t.terminal("web", Some("8080:80")).unwrap().1,
            [
                "--context",
                "local",
                "--namespace",
                "demo",
                "port-forward",
                "--address=127.0.0.1",
                "web",
                "8080:80"
            ]
        );
        for v in ["0:80", "80:65536", "1:2;echo", "1:2:3", "80"] {
            assert!(t.terminal("web", Some(v)).is_err())
        }
        t.context = "a;echo".into();
        assert!(t.terminal("web", None).is_err());
    }
    #[test]
    fn scope_and_operations() {
        for service in [Service::Docker, Service::Kubernetes] {
            let target = Target {
                service,
                context: "example".into(),
                namespace: "test".into(),
            };
            for tab in 0..4 {
                let args = target.args(tab, None).unwrap();
                assert_eq!(&args[..2], ["--context", "example"]);
                if service == Service::Kubernetes {
                    assert_eq!(
                        &args[2..6],
                        ["--namespace", "test", "--request-timeout=12s", "get"]
                    )
                } else {
                    assert!(args.contains(&"ls") || args.contains(&"ps"))
                }
            }
            for bad in ["", "--help", "a b", "a/b", "a;echo"] {
                assert!(target.args(0, Some(bad)).is_err())
            }
            assert!(target.args(1, Some("demo")).is_err());
            assert!(target.args(0, Some("api-1")).unwrap().ends_with(&["api-1"]));
        }
    }
    #[test]
    #[ignore = "Uses the active local contexts"]
    fn local_contexts() {
        for service in [Service::Docker, Service::Kubernetes] {
            let target = service.connect().unwrap();
            for tab in 0..4 {
                let data = target.query(tab, None).unwrap();
                println!(
                    "{} {}: {} rows",
                    service.name(),
                    service.tabs()[tab],
                    data.lines().count()
                );
            }
        }
    }
}
