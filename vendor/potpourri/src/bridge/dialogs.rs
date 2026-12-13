use super::{
    ActionAnswer, ActionPrompt, ActionResult, ChoicePrompt, FilePrompt, FilePromptOption, MAX_TEXT, decode,
};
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
    Prompt(ActionPrompt),
    Result(Vec<u8>),
}

// Drain the pipe concurrently so a large document cannot block the worker before it exits.
fn read_messages(mut output: impl Read, send: &mpsc::Sender<Result<Message>>) -> Result<()> {
    for index in 0..=MAX_PROMPTS {
        let mut tag = [0];
        output
            .read_exact(&mut tag)
            .context("Java stopped without an action response")?;
        if !matches!(tag[0], 6..=8) {
            let mut bytes = vec![tag[0]];
            output.take(MAX_RESPONSE as u64).read_to_end(&mut bytes)?;
            ensure!(bytes.len() <= MAX_RESPONSE, "Action response too large");
            send.send(Ok(Message::Result(bytes))).ok();
            return Ok(());
        }
        ensure!(index < MAX_PROMPTS, "Too many plugin dialogs");
        let preview = match tag[0] {
            6 => ActionPrompt::Confirm(read_text(&mut output, 8192)?),
            7 => ActionPrompt::Files(read_file_prompt(&mut output)?),
            _ => ActionPrompt::Choice(read_choice_prompt(&mut output)?),
        };
        if send.send(Ok(Message::Prompt(preview))).is_err() {
            break;
        }
    }
    Ok(())
}

fn read_byte(input: &mut impl Read) -> Result<u8> {
    let mut byte = [0];
    input.read_exact(&mut byte)?;
    Ok(byte[0])
}

fn read_text(input: &mut impl Read, max: usize) -> Result<String> {
    let mut size = [0; 4];
    input.read_exact(&mut size)?;
    let size = u32::from_be_bytes(size) as usize;
    ensure!((1..=max).contains(&size), "Invalid dialog text size");
    let mut data = vec![0; size];
    input.read_exact(&mut data)?;
    let value = String::from_utf8(data)?;
    ensure!(
        !value.trim().is_empty() && !value.contains('\0'),
        "Invalid dialog text"
    );
    Ok(value)
}

fn read_file_prompt(input: &mut impl Read) -> Result<FilePrompt> {
    let flags = read_byte(input)?;
    ensure!(
        flags & !7 == 0 && flags & 3 != 0,
        "Invalid file chooser flags"
    );
    let title = read_text(input, 512)?;
    let count = read_byte(input)?;
    ensure!(count <= 4, "Too many file chooser options");
    let mut options = Vec::with_capacity(count as usize);
    for _ in 0..count {
        let label = read_text(input, 512)?;
        let checked = read_byte(input)?;
        ensure!(checked <= 1, "Invalid file chooser option state");
        options.push(FilePromptOption {
            label,
            checked: checked != 0,
        });
    }
    Ok(FilePrompt {
        title,
        files: flags & 1 != 0,
        directories: flags & 2 != 0,
        multiple: flags & 4 != 0,
        options,
    })
}

fn read_choice_prompt(input: &mut impl Read) -> Result<ChoicePrompt> {
    let mut ticket = [0; 4];
    input.read_exact(&mut ticket)?;
    let ticket = u32::from_be_bytes(ticket);
    ensure!((1..i32::MAX as u32).contains(&ticket), "Invalid dialog choice ticket");
    let title = read_text(input, 512)?;
    let count = read_byte(input)?;
    ensure!((1..=32).contains(&count), "Invalid dialog choice count");
    let options = (0..count)
        .map(|_| read_text(input, 512))
        .collect::<Result<Vec<_>>>()?;
    Ok(ChoicePrompt { ticket, title, options })
}

fn write_answer(
    input: &mut impl Write,
    prompt: &ActionPrompt,
    answer: ActionAnswer,
) -> Result<bool> {
    match (prompt, answer) {
        (ActionPrompt::Confirm(_), ActionAnswer::Confirm(accepted)) => {
            input.write_all(&[u8::from(accepted)])?;
            Ok(!accepted)
        }
        (ActionPrompt::Files(_), ActionAnswer::Files(None)) => {
            input.write_all(&[0])?;
            Ok(false)
        }
        (ActionPrompt::Files(prompt), ActionAnswer::Files(Some(selection))) => {
            let count = selection.paths.len();
            ensure!(
                count > 0 && count <= if prompt.multiple { 32 } else { 1 },
                "Invalid file selection count"
            );
            ensure!(
                selection.options.len() == prompt.options.len(),
                "Invalid file chooser option count"
            );
            const ROOTS_FLAG: u8 = 0x80;
            ensure!(
                selection.roots.len() <= 32,
                "Too many authorized chooser roots"
            );
            if !selection.roots.is_empty() {
                ensure!(
                    selection
                        .paths
                        .iter()
                        .all(|path| selection.roots.iter().any(|root| path.starts_with(root))),
                    "File selection is outside the authorized chooser roots"
                );
            }
            let flags = if selection.roots.is_empty() {
                0
            } else {
                ROOTS_FLAG
            };
            let mut payload = vec![count as u8 | flags];
            for path in selection.paths {
                ensure!(path.is_absolute(), "File selection must be absolute");
                let path = path.to_str().context("Unsupported file path encoding")?;
                ensure!(
                    path.len() <= 4096 && !path.contains('\0'),
                    "Unsupported file path"
                );
                super::string(&mut payload, path);
            }
            payload.extend(selection.options.into_iter().map(u8::from));
            if !selection.roots.is_empty() {
                payload.push(selection.roots.len() as u8);
                for root in selection.roots {
                    ensure!(
                        root.is_absolute(),
                        "Authorized chooser root must be absolute"
                    );
                    let root = root.to_str().context("Unsupported chooser root encoding")?;
                    ensure!(
                        root.len() <= 4096 && !root.contains('\0'),
                        "Unsupported chooser root"
                    );
                    super::string(&mut payload, root);
                }
            }
            input.write_all(&payload)?;
            Ok(false)
        }
        (ActionPrompt::Choice(prompt), ActionAnswer::Choice { ticket, index }) => {
            ensure!(ticket == prompt.ticket, "Stale action dialog choice");
            let index = match index {
                Some(index) => {
                    ensure!(index < prompt.options.len(), "Invalid action dialog choice index");
                    index as i32
                }
                None => -1,
            };
            input.write_all(&ticket.to_be_bytes())?;
            input.write_all(&index.to_be_bytes())?;
            Ok(index == -1)
        }
        _ => bail!("Unexpected action dialog answer"),
    }
}

pub(super) fn exchange(
    mut child: Child,
    writable: bool,
    mut answer: impl FnMut(&ActionPrompt) -> Result<ActionAnswer>,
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
        let mut chooser_cancelled = false;
        let bytes = loop {
            let remaining = deadline.saturating_duration_since(Instant::now());
            let message = receive
                .recv_timeout(remaining)
                .context("Java action timed out or disconnected")??;
            match message {
                Message::Prompt(preview) => {
                    ensure!(!cancelled, "Unexpected dialog after cancellation");
                    let waiting = Instant::now();
                    let response = answer(&preview)?;
                    deadline += waiting.elapsed();
                    if let ActionAnswer::Files(selection) = &response {
                        chooser_cancelled = selection.is_none();
                    }
                    cancelled = write_answer(&mut input, &preview, response)?;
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
        if cancelled || (chooser_cancelled && bytes == [255]) {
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
    fn file_prompt_exchange_preserves_selection_and_accessory() -> Result<()> {
        let mut bytes = vec![7, 1];
        super::super::string(&mut bytes, "Choose profile");
        bytes.push(1);
        super::super::string(&mut bytes, "Show details");
        bytes.extend([0, 255]);
        let (send, receive) = mpsc::channel();
        read_messages(bytes.as_slice(), &send)?;
        let Message::Prompt(prompt @ ActionPrompt::Files(_)) = receive.recv()?? else {
            bail!("Expected a file prompt");
        };
        let ActionPrompt::Files(request) = &prompt else {
            unreachable!();
        };
        assert_eq!(request.title, "Choose profile");
        assert!(request.files && !request.directories && !request.multiple);
        assert_eq!(request.options.len(), 1);
        assert!(!request.options[0].checked);
        let mut cancel = Vec::new();
        assert!(!write_answer(
            &mut cancel,
            &prompt,
            ActionAnswer::Files(None)
        )?);
        assert_eq!(cancel, [0]);

        let path = std::env::temp_dir().join("fixture.profile");
        let mut answer = Vec::new();
        assert!(!write_answer(
            &mut answer,
            &prompt,
            ActionAnswer::Files(Some(super::super::FileSelection {
                paths: vec![path.clone()],
                options: vec![true],
                roots: vec![std::env::temp_dir()],
            })),
        )?);
        let mut expected = vec![0x81];
        super::super::string(
            &mut expected,
            path.to_str().context("Unsupported fixture path")?,
        );
        expected.extend([1, 1]);
        super::super::string(
            &mut expected,
            std::env::temp_dir().to_str().context("Unsupported root")?,
        );
        assert_eq!(answer, expected);
        assert!(matches!(receive.recv()??, Message::Result(bytes) if bytes == [255]));
        Ok(())
    }

    #[test]
    fn rejects_mismatched_file_prompt_answers() -> Result<()> {
        let prompt = ActionPrompt::Files(read_file_prompt(&mut &b"\x01\0\0\0\x01T\0"[..])?);
        for answer in [
            ActionAnswer::Confirm(true),
            ActionAnswer::Files(Some(super::super::FileSelection {
                paths: vec!["relative.txt".into()],
                options: Vec::new(),
                roots: Vec::new(),
            })),
            ActionAnswer::Files(Some(super::super::FileSelection {
                paths: vec![std::env::temp_dir().join("unapproved.profile")],
                options: Vec::new(),
                roots: vec![std::env::temp_dir().join("approved")],
            })),
        ] {
            let mut output = Vec::new();
            assert!(write_answer(&mut output, &prompt, answer).is_err());
            assert!(output.is_empty());
        }
        Ok(())
    }

    #[test]
    fn choice_transport_preserves_ordinal_and_cancel() -> Result<()> {
        let wire = b"\x08\0\0\0\x07\0\0\0\x01T\x02\0\0\0\x01X\0\0\0\x01X\xff";
        let (send, receive) = mpsc::channel();
        read_messages(&wire[..], &send)?;
        let Message::Prompt(prompt @ ActionPrompt::Choice(_)) = receive.recv()?? else {
            bail!("Expected choice prompt");
        };
        let ActionPrompt::Choice(choice) = &prompt else { unreachable!() };
        assert_eq!(choice.options, ["X", "X"]);
        assert!(matches!(receive.recv()??, Message::Result(bytes) if bytes == [255]));

        let mut selected = Vec::new();
        assert!(!write_answer(&mut selected, &prompt, ActionAnswer::Choice {
            ticket: 7, index: Some(1),
        })?);
        assert_eq!(selected, [0, 0, 0, 7, 0, 0, 0, 1]);

        let mut refused = Vec::new();
        assert!(write_answer(&mut refused, &prompt, ActionAnswer::Choice {
            ticket: 7, index: None,
        })?);
        assert_eq!(refused, [0, 0, 0, 7, 255, 255, 255, 255]);
        for answer in [
            ActionAnswer::Choice { ticket: 6, index: Some(1) },
            ActionAnswer::Choice { ticket: 7, index: Some(2) },
            ActionAnswer::Confirm(true),
        ] {
            let mut out = Vec::new();
            assert!(write_answer(&mut out, &prompt, answer).is_err());
            assert!(out.is_empty());
        }
        Ok(())
    }

    #[test]
    fn rejects_invalid_or_excessive_prompts() {
        for bytes in [
            vec![6, 0, 0, 0, 0],
            vec![7, 0],
            vec![7, 9],
            b"\x08\0\0\0\0".to_vec(),
            b"\x08\0\0\0\x01\0\0\0\x01T\x00".to_vec(),
            b"\x08\0\0\0\x01\0\0\0\x01T\x21".to_vec(),
            b"\x08\0\0\0\x01\0\0\0\x01T\x01\0\0\x02\x01".to_vec(),
            b"\x08\0\0\0\x01\0\0\0\x01T\x01\0\0\0\x01\0".to_vec(),
            b"\x07\x01\0\0\0\x01T\x05".to_vec(),
            b"\x07\x01\0\0\0\x01T\x01\0\0\0\x01C\x02".to_vec(),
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
