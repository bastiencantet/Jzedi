use super::Control;
use anyhow::{Result, ensure};
use std::io::Read;
use std::ops::Range;

pub(super) const TABLE_RECORD: u8 = 23;
pub(super) const TABLE_PAYLOAD_LIMIT: usize = 16 * 1024;
const TABLE_ROW_LIMIT: usize = 64;
const TABLE_COLUMN_LIMIT: usize = 16;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum TableSort {
    Unsorted,
    Ascending,
    Descending,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum TableAction {
    SelectRow(usize),
    SortColumn(usize),
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct ProjectedColumn {
    pub label: String,
    pub sortable: bool,
    pub sort: TableSort,
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct ProjectedRow {
    pub cells: Vec<String>,
    pub selected: bool,
    pub control: Option<usize>,
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct ProjectedTable {
    pub token: u64,
    pub controls: Range<usize>,
    pub columns: Vec<ProjectedColumn>,
    pub rows: Vec<ProjectedRow>,
}

impl ProjectedTable {
    pub(super) fn command(&self, action: TableAction) -> Option<i32> {
        match action {
            TableAction::SelectRow(row) => {
                self.rows.get(row)?.control?;
                Some(row as i32)
            }
            TableAction::SortColumn(column) => self
                .columns
                .get(column)?
                .sortable
                .then_some(512 + column as i32),
        }
    }
}

fn read<const N: usize>(data: &mut &[u8]) -> Result<[u8; N]> {
    let mut buffer = [0; N];
    data.read_exact(&mut buffer)?;
    Ok(buffer)
}

fn text(data: &mut &[u8]) -> Result<String> {
    let size = usize::from(u16::from_be_bytes(read(data)?));
    ensure!(
        size <= 4096 && size <= data.len(),
        "Invalid table text size"
    );
    let (value, remaining) = data.split_at(size);
    *data = remaining;
    Ok(std::str::from_utf8(value)?.to_owned())
}

pub(super) fn decode(
    mut data: &[u8],
    controls: &[Control],
    wire_controls: &[Option<usize>],
    previous: &[ProjectedTable],
) -> Result<ProjectedTable> {
    ensure!(
        data.len() <= TABLE_PAYLOAD_LIMIT,
        "Oversized table projection"
    );
    let token = u64::from_be_bytes(read(&mut data)?);
    let start = usize::from(u16::from_be_bytes(read(&mut data)?));
    let row_count = usize::from(u16::from_be_bytes(read(&mut data)?));
    let [column_count] = read(&mut data)?;
    let column_count = usize::from(column_count);
    ensure!(
        token != 0
            && !previous.iter().any(|table| table.token == token)
            && (1..=TABLE_ROW_LIMIT).contains(&row_count)
            && (1..=TABLE_COLUMN_LIMIT).contains(&column_count),
        "Invalid projected table dimensions or identity"
    );
    let span = wire_controls
        .get(start..=start + row_count)
        .ok_or_else(|| anyhow::anyhow!("Table refers outside its frame"))?;
    let first = span[0].ok_or_else(|| anyhow::anyhow!("Missing table header"))?;
    ensure!(
        span.iter()
            .enumerate()
            .all(|(offset, ordinal)| *ordinal == Some(first + offset))
            && previous
                .last()
                .is_none_or(|table| table.controls.end <= first),
        "Overlapping or interrupted table projection"
    );
    let mut columns = Vec::with_capacity(column_count);
    for _ in 0..column_count {
        let [flags] = read(&mut data)?;
        ensure!(flags <= 5, "Invalid table column flags");
        columns.push(ProjectedColumn {
            label: text(&mut data)?,
            sortable: flags & 1 != 0,
            sort: match flags >> 1 {
                1 => TableSort::Ascending,
                2 => TableSort::Descending,
                _ => TableSort::Unsorted,
            },
        });
    }
    let header = columns
        .iter()
        .map(|column| column.label.as_str())
        .collect::<Vec<_>>()
        .join(" | ");
    ensure!(
        matches!(&controls[first], Control::Item(value) if value == &header),
        "Table header differs from the legacy control"
    );
    let mut rows = Vec::with_capacity(row_count);
    for control in &controls[first + 1..=first + row_count] {
        let [flags] = read(&mut data)?;
        ensure!(flags <= 3, "Invalid table row flags");
        let selected = flags & 1 != 0;
        let cells = (0..column_count)
            .map(|_| text(&mut data))
            .collect::<Result<Vec<_>>>()?;
        let label = format!("{}{}", if selected { "✓ " } else { "" }, cells.join(" | "));
        let action = match control {
            Control::Item(value) if flags & 2 == 0 && value == &label => None,
            Control::Button {
                index,
                label: value,
                enabled: true,
            } if flags & 2 != 0 && value == &label => Some(*index),
            _ => anyhow::bail!("Table row differs from the legacy control"),
        };
        rows.push(ProjectedRow {
            cells,
            selected,
            control: action,
        });
    }
    ensure!(data.is_empty(), "Trailing table metadata");
    Ok(ProjectedTable {
        token,
        controls: first..first + row_count + 1,
        columns,
        rows,
    })
}

#[cfg(test)]
mod tests {
    use super::super::{SERVICE_MENU_ICON_RECORD, ServiceMenuIcon, receive};
    use super::*;

    fn field(payload: &mut Vec<u8>, value: &str) {
        payload.extend((value.len() as u16).to_be_bytes());
        payload.extend(value.as_bytes());
    }

    fn metadata(start: u16) -> Vec<u8> {
        let mut payload = 89u64.to_be_bytes().to_vec();
        payload.extend(start.to_be_bytes());
        payload.extend(1u16.to_be_bytes());
        payload.extend([2, 3]);
        field(&mut payload, "Name");
        payload.push(0);
        field(&mut payload, "Value");
        payload.push(3);
        field(&mut payload, "α | β");
        field(&mut payload, "🧪");
        payload
    }

    fn record(wire: &mut Vec<u8>, kind: u8, value: &[u8]) {
        wire.push(kind);
        wire.extend((value.len() as u32).to_be_bytes());
        wire.extend(value);
    }

    fn prefix() -> Vec<u8> {
        let mut wire = Vec::new();
        record(&mut wire, 0, b"Details");
        record(&mut wire, 22, b"1");
        record(&mut wire, 2, b"Name | Value");
        record(&mut wire, 5, "✓ α | β | 🧪".as_bytes());
        record(&mut wire, 5, b"After");
        wire
    }

    #[test]
    fn structured_table_preserves_legacy_controls_and_literal_cell_text() -> Result<()> {
        let mut legacy = prefix();
        legacy.push(255);
        let before = receive(&mut legacy.as_slice())?;
        assert!(before.projected_tables.is_empty());

        let mut wire = prefix();
        record(&mut wire, TABLE_RECORD, &metadata(2));
        wire.push(255);
        let after = receive(&mut wire.as_slice())?;
        assert_eq!(before.controls, after.controls);
        let table = &after.projected_tables[0];
        assert_eq!(table.controls, 1..3);
        assert_eq!(table.rows[0].cells[0], "α | β");
        assert_eq!(table.rows[0].cells[1], "🧪");
        assert!(table.rows[0].selected);
        assert_eq!(table.rows[0].control, Some(0));
        assert_eq!(table.columns[0].sort, TableSort::Ascending);
        assert_eq!(table.command(TableAction::SortColumn(0)), Some(512));
        assert_eq!(table.command(TableAction::SortColumn(1)), None);
        assert_eq!(table.command(TableAction::SelectRow(1)), None);
        assert!(
            matches!(&after.controls[3], Control::Button { index: 1, label, .. } if label == "After")
        );
        Ok(())
    }

    #[test]
    fn structured_tables_in_distinct_tabs_keep_their_own_span_and_indices() -> Result<()> {
        let mut wire = prefix();
        record(&mut wire, 0, b"Another tab");
        record(&mut wire, 2, b"Name | Value");
        record(&mut wire, 5, "✓ α | β | 🧪".as_bytes());
        record(&mut wire, 5, b"Another action");
        record(&mut wire, TABLE_RECORD, &metadata(2));
        let mut second = metadata(6);
        second[..8].copy_from_slice(&90u64.to_be_bytes());
        record(&mut wire, TABLE_RECORD, &second);
        wire.push(255);
        let frame = receive(&mut wire.as_slice())?;
        let [first, second] = frame.projected_tables.as_slice() else {
            anyhow::bail!("Expected two separate tables");
        };
        assert_eq!(first.controls, 1..3);
        assert_eq!(second.controls, 5..7);
        assert_eq!(first.rows[0].control, Some(0));
        assert_eq!(second.rows[0].control, Some(2));
        assert!(
            matches!(&frame.controls[7], Control::Button { index: 3, label, .. } if label == "Another action")
        );
        Ok(())
    }

    #[test]
    fn structured_tables_share_one_metadata_budget_per_frame() -> Result<()> {
        let frame = |extra, decorate| {
            let mut wire = Vec::new();
            let mut records = Vec::new();
            for index in 0..2u16 {
                let column = "C".repeat(4077 + usize::from(index) * extra);
                let cell = "V".repeat(4096);
                record(&mut wire, 2, column.as_bytes());
                record(&mut wire, 2, cell.as_bytes());
                let mut payload = (u64::from(index) + 1).to_be_bytes().to_vec();
                payload.extend((2 * index).to_be_bytes());
                payload.extend(1u16.to_be_bytes());
                payload.extend([1, 0]);
                field(&mut payload, &column);
                payload.push(0);
                field(&mut payload, &cell);
                records.push(payload);
            }
            assert_eq!(
                records.iter().map(Vec::len).sum::<usize>(),
                TABLE_PAYLOAD_LIMIT + extra
            );
            let mut menu = 42u64.to_be_bytes().to_vec();
            menu.extend(128u16.to_be_bytes());
            let title = "M".repeat(800);
            for id in 0..128u32 {
                menu.extend([1, if id % 2 == 0 { 1 } else { 6 }]);
                menu.extend(id.to_be_bytes());
                field(&mut menu, &title);
            }
            record(&mut wire, 19, &menu);
            for payload in records {
                record(&mut wire, TABLE_RECORD, &payload);
            }
            if decorate {
                let mut icons = 42u64.to_be_bytes().to_vec();
                icons.push(128);
                for id in 0..128u8 {
                    icons.extend([id, if id % 2 == 0 { 1 } else { 2 }]);
                }
                assert_eq!(icons.len(), 265);
                record(&mut wire, SERVICE_MENU_ICON_RECORD, &icons);
            }
            wire.push(255);
            wire
        };
        let legacy = receive(&mut frame(0, false).as_slice())?;
        let decorated = receive(&mut frame(0, true).as_slice())?;
        assert_eq!(legacy.projected_tables.len(), 2);
        assert_eq!(decorated.projected_tables, legacy.projected_tables);
        assert_eq!(decorated.controls, legacy.controls);
        let menu = decorated.menu.unwrap();
        assert_eq!(menu.entries, legacy.menu.unwrap().entries);
        assert_eq!(menu.icons.len(), 128);
        assert_eq!(menu.icons.get(&0), Some(&ServiceMenuIcon::Stop));
        assert_eq!(menu.icons.get(&127), Some(&ServiceMenuIcon::Copy));
        let Err(over_budget) = receive(&mut frame(1, true).as_slice()) else {
            panic!("Menu metadata cannot extend the shared table budget");
        };
        assert_eq!(
            over_budget.to_string(),
            "Table projections exceed the frame budget"
        );
        Ok(())
    }

    #[test]
    fn structured_table_rejects_bad_dimensions_text_spans_and_budget() {
        let valid = metadata(2);
        let reject = |metadata: &[u8]| {
            let mut wire = prefix();
            record(&mut wire, TABLE_RECORD, metadata);
            wire.push(255);
            assert!(receive(&mut wire.as_slice()).is_err());
        };

        reject(&metadata(1)); // A metadata-only editor record is not a table header.
        reject(&metadata(3)); // An action cannot stand in for the header.
        reject(&valid[..valid.len() - 1]);
        let mut unicode = valid.clone();
        *unicode.last_mut().unwrap() = 0xff;
        reject(&unicode);
        let mut dimensions = valid.clone();
        dimensions[10..12].copy_from_slice(&u16::MAX.to_be_bytes());
        reject(&dimensions);
        let mut trailing = valid.clone();
        trailing.push(0);
        reject(&trailing);
        reject(&vec![0; TABLE_PAYLOAD_LIMIT + 1]);

        let mut crossing = Vec::new();
        record(&mut crossing, 0, b"Details");
        record(&mut crossing, 2, b"Name | Value");
        record(&mut crossing, 0, b"Next tab");
        record(&mut crossing, TABLE_RECORD, &metadata(1));
        crossing.push(255);
        assert!(receive(&mut crossing.as_slice()).is_err());

        let mut duplicate = prefix();
        record(&mut duplicate, TABLE_RECORD, &valid);
        record(&mut duplicate, TABLE_RECORD, &valid);
        duplicate.push(255);
        assert!(receive(&mut duplicate.as_slice()).is_err());

        let mut late = prefix();
        record(&mut late, TABLE_RECORD, &valid);
        record(&mut late, 0, b"Late tab");
        late.push(255);
        assert!(receive(&mut late.as_slice()).is_err());

        let mut full = prefix();
        for _ in 5..512 {
            record(&mut full, 1, b"Filler");
        }
        let mut legacy = full.clone();
        legacy.push(255);
        assert!(receive(&mut legacy.as_slice()).is_ok());
        record(&mut full, TABLE_RECORD, &valid);
        full.push(255);
        assert!(receive(&mut full.as_slice()).is_err());

        let mut byte_full = prefix();
        let used = byte_full.len() - 5 * 5; // Each of the five records has a five-byte header.
        record(&mut byte_full, 1, &vec![b'x'; 262144 - used]);
        let mut legacy = byte_full.clone();
        legacy.push(255);
        assert!(receive(&mut legacy.as_slice()).is_ok());
        record(&mut byte_full, TABLE_RECORD, &valid);
        byte_full.push(255);
        assert!(receive(&mut byte_full.as_slice()).is_err());
    }
}
