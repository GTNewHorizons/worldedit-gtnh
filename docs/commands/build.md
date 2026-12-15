# `//build`

Paste your clipboard at the active schematic preview position.

Large builds run over several ticks and can be undone with [`//undo`](undo.md). The preview closes automatically once the build finishes.

## Usage

```
//build [-as]
```

## Flags

Flags go right after the command, before the arguments.

| Flag | Meaning |
|---|---|
| `-a` | Skip air blocks. |
| `-s` | Select the built area afterwards. |

## Examples

| Command | What it does |
|---|---|
| `//build` | Paste the schematic at the active preview anchor. |
| `//build -as` | Paste without air and select the built area. |

[All commands](../README.md)
