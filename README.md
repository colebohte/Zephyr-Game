# Zephyr

Zephyr is a small, standalone Java voxel sandbox. It is an independent implementation, with original code and no bundled game assets or external libraries.

## Requirements

- Java 17 or newer

## Run

On Windows, double-click `run.bat`, or run these commands from this folder:

```powershell
.\build.bat
java -cp out zephyr.Zephyr
```

Run the built-in checks without opening a window:

```powershell
.\build.bat
java -cp out zephyr.Zephyr --self-test
```

## Controls

- **W A S D** — move
- **Space** — jump
- **Shift** — descend while flying
- **Mouse drag** — look around
- **Left click** — remove the targeted block
- **Right click** — place the selected block
- **1–9, 0, -, =, [** or **mouse wheel** — select a block
- **G** — toggle creative flight
- **F5** — save your world
- **Escape** — pause and open the game menu

The world is generated locally and saved periodically after edits and when you quit. Use the pause menu to save, toggle creative flight or the day/night cycle, or save and quit. Press **F5** to save at any time. World saves are stored in `.zephyr/worlds/meadow.zph` in your home folder.

Worlds have rolling grasslands, sandy shores, lakes, snowy hills, trees, underground caves, and mineable coal, iron, and crystal ore. A gold outline shows the block under your crosshair. There is no network connection or account requirement.
