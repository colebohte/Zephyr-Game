# Zephyr

Zephyr is a Java voxel game and an ongoing ClassiCube client port. It currently supports local sandbox play and an initial subset of the Classic multiplayer protocol, including login, map transfer, block updates, chat (including CPE LongerMessages and TextColors), player movement and PlayerClick events, extended entity coordinates and ExtEntityTeleport updates, the CPE ExtPlayerList v2 roster, server weather, EnvColors sky/fog effects, HackControl movement permissions, BlockPermissions, server selection cuboids, HeldBlock/SetHotbar updates, and TwoWayPing replies.

## Requirements

- Java 17 or newer

## Run

On Windows, double-click `run.bat`, or run these commands from this folder:

```powershell
.\build.bat
java -cp out zephyr.Zephyr
```

Connect to a Classic server with:

```powershell
.\run.bat --connect classicube://example.org --username Player --mppass <key>
```

The `--mppass` option is optional for servers that do not require it. You can also use `--connect host[:port]`.

Run the built-in checks without opening a window:

```powershell
.\build.bat
java -cp out zephyr.Zephyr --self-test
```

## Controls

- **W A S D** — move
- **Space** — jump
- **Control** — sprint when allowed
- **Shift** — descend while flying
- **Mouse drag** — look around
- **Left click** — remove the targeted block
- **Right click** — place the selected block
- **1–9, 0, -, =, [** or **mouse wheel** — select a block
- **G** — toggle creative flight
- **F5** — save your world
- **Escape** — pause and open the game menu
- **Tab** — show the multiplayer player list

The world is generated locally and saved periodically after edits and when you quit. Use the pause menu to save, toggle creative flight or the day/night cycle, or save and quit. Press **F5** to save at any time. World saves are stored in `.zephyr/worlds/meadow.zph` in your home folder.

Worlds have rolling grasslands, sandy shores, lakes, snowy hills, trees, underground caves, and mineable coal, iron, and crystal ore. A gold outline shows the block under your crosshair. The multiplayer implementation is in progress and does not yet support the complete Classic/CPE feature set.
