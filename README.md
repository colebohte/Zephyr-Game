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
- **Shift** — descend while in the air
- **Mouse drag** — look around
- **Left click** — remove the targeted block
- **Right click** — place the selected block
- **1–6** or **mouse wheel** — select a block
- **Escape** — clear movement keys

The world is generated locally when the game starts. It has no network connection or account requirement.
