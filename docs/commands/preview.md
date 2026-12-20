# `//preview`

View, move, rotate, flip, and inspect a 3D preview of a schematic or clipboard before building it with [`//build`](build.md).

## Usage

```
//preview
//preview [on]
//preview [off]
//preview [gui]
//preview [browse]
//preview [here]
//preview [move <dx> <dy> <dz>]
//preview [pos <x> <y> <z>]
```

Also typed: `//prev`

## Subcommands

| Subcommand | What it does |
|---|---|
| `//preview` | Toggle the preview on/off, or open the schematic browser when your clipboard is empty. |
| `on` | Show a preview of your current clipboard at your placement position. |
| `off` | Hide and clear the active preview. |
| `gui` | Open the schematic viewer GUI (browser or control panel). |
| `browse` | Open the schematic browser window to pick and load a schematic. |
| `here` | Move the active preview anchor to your current placement position. |
| `move <dx> <dy> <dz>` | Shift the active preview anchor by the given block offsets. |
| `pos <x> <y> <z>` | Place the active preview anchor at the exact coordinates `(x, y, z)`. |

## Examples

| Command | What it does |
|---|---|
| `//preview browse` | Open the schematic selector window. |
| `//preview gui` | Open the preview movement/rotation control panel. |
| `//preview move 10 0 -5` | Shift the preview 10 blocks East and 5 blocks North. |
| `//preview here` | Snap the preview back to where you stand. |

Copying or cutting a wand selection (`//copy`, `//cut`) also activates the 3D preview automatically when `autoPreviewOnCopy` is enabled in `worldedit.cfg`. Press `V` to open the preview controls to move, rotate, flip, slice, and build the copied selection (or `Shift+V` to open the schematic browser).

[All commands](../README.md)
