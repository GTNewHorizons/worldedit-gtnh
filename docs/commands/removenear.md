# `//removenear`

Remove a type of block around you.

## Usage

```
//removenear <block> [<size>]
```

## Arguments

| Argument | Meaning |
|---|---|
| `block` | The [block](../patterns.md#blocks) to remove. Without a data value, all of them are removed. |
| `size` | How far to go. 50 by default. |

## Examples

| Command | What it does |
|---|---|
| `//removenear torch 20` | Remove the torches nearby. |
| `//removenear wool:14` | Remove the red wool nearby, and leave the other colors. |
| `//removenear 2417:0` | Remove the [GregTech machines](../patterns.md#gregtech-machines) that lost their machine. |

[All commands](../README.md)
