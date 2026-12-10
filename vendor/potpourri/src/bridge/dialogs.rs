use super::{ActionResult, MAX_TEXT, decode};
use anyhow::{Context, Result, bail, ensure};
use std::{
    io::{Read, Write},
    process::Child,
    sync::mpsc,
    time::{Duration, Instant},
};

const MAX_RESPONSE: usize = MAX_TEXT + 340_000;
const MAX_PROMPTS: usize = 8;

enum Message {
    Prompt(String),
    Result(Vec<u8>),
}

// Drain the pipe concurrently so a large document cannot block the worker before it exits.
fn read_messages(mut output: impl Read, send: &mpsc::Sender<Result<Message>>) -> Result<()> {
    for index in 0..=MAX_PROMPTS {
        let mut tag = [0];
        output
            .read_exact(&mut tag)
            .context("Java stopped without an action response")?;
        if tag[0] != 6 {
            let mut bytes = vec![tag[0]];
            output.take(MAX_RESPONSE as u64).read_to_end(&mut bytes)?;
            ensure!(bytes.len() <= MAX_RESPONSE, "Action response too large");
            send.send(Ok(Message::Result(bytes))).ok();
            return Ok(());
        }
        ensure!(index < MAX_PROMPTS, "Too many plugin dialogs");
        let mut size = [0; 4];
        output.read_exact(&mut size)?;
        let size = u32::from_be_bytes(size) as usize;
        ensure!((1..=8192).contains(&size), "Invalid dialog preview size");
        let mut data = vec![0; size];
        output.read_exact(&mut data)?;
        let preview = String::from_utf8(data)?;
        ensure!(
            !preview.trim().is_empty() && !preview.contains('\0'),
            "Invalid dialog preview"
        );
        if send.send(Ok(Message::Prompt(preview))).is_err() {
            break;
        }
    }
    Ok(())
}

pub(super) fn exchange(
    mut child: Child,
    writable: bool,
    mut confirm: impl FnMut(&str) -> Result<bool>,
) -> Result<ActionResult> {
    let result = (|| {
        let output = child.stdout.take().context("Missing action output")?;
        let mut input = child.stdin.take().context("Missing dialog input")?;
        let (send, receive) = mpsc::channel();
        std::thread::Builder::new()
            .name("plugin-dialogs".into())
            .spawn(move || {
                if let Err(error) = read_messages(output, &send) {
                    drop(send.send(Err(error)));
                }
            })?;
        let mut deadline = Instant::now() + Duration::from_secs(10);
        let mut cancelled = false;
        let bytes = loop {
            let remaining = deadline.saturating_duration_since(Instant::now());
            let message = receive
                .recv_timeout(remaining)
                .context("Java action timed out or disconnected")??;
            match message {
                Message::Prompt(preview) => {
                    ensure!(!cancelled, "Unexpected dialog after cancellation");
                    let waiting = Instant::now();
                    let accepted = confirm(&preview)?;
                    deadline += waiting.elapsed();
                    cancelled = !accepted;
                    input.write_all(&[u8::from(accepted)])?;
                }
                Message::Result(bytes) => break bytes,
            }
        };
        drop(input);
        loop {
            if let Some(status) = child.try_wait()? {
                ensure!(
                    status.success(),
                    "Java action stopped ({status}). Check Java 17+ and plugin dependencies."
                );
                break;
            }
            if Instant::now() >= deadline {
                bail!("Java action exceeded 10 seconds");
            }
            std::thread::sleep(Duration::from_millis(10));
        }
        if cancelled {
            return Ok(ActionResult {
                panel: None,
                edit: None,
            });
        }
        decode(&bytes, writable)
    })();
    if result.is_err() && child.try_wait()?.is_none() {
        let killed = child.kill();
        child.wait()?;
        killed?;
    }
    result
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_invalid_or_excessive_prompts() {
        for bytes in [
            vec![6, 0, 0, 0, 0],
            vec![6, 0, 0, 32, 1],
            vec![6, 0, 0, 0, 1, 255],
            vec![6, 0, 0, 0, 1, 0],
            vec![6, 0, 0, 0, 2, 65],
            [6, 0, 0, 0, 1, 65].repeat(MAX_PROMPTS + 1),
        ] {
            let (send, _receive) = mpsc::channel();
            assert!(read_messages(&bytes[..], &send).is_err());
        }
    }
}
