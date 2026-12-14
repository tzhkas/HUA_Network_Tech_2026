# LEGOSYNC Wireshark Lua Dissector

This Wireshark dissector decodes and labels all `LEGOSYNC/1.0` traffic on TCP port `9000` and UDP discovery on port `9001`.

## How to Install in Wireshark

### On macOS (Nikos' MacBook):
1. Open Wireshark and go to **About Wireshark** > **Folders** tab.
2. Double-click the **Personal Lua Plugins** folder path (typically `~/.local/lib/wireshark/plugins` or `~/.config/wireshark/plugins`).
3. Copy `legosync.lua` into that folder:
   ```bash
   cp wireshark/legosync.lua ~/.local/lib/wireshark/plugins/
   ```
4. Restart Wireshark or press `Ctrl + Shift + L` (`Cmd + Shift + L` on Mac) to reload Lua plugins.

### On Windows:
1. Copy `legosync.lua` to `%APPDATA%\Wireshark\plugins\`:
   ```powershell
   New-Item -ItemType Directory -Force -Path "$env:APPDATA\Wireshark\plugins" | Out-Null
   Copy-Item wireshark\legosync.lua "$env:APPDATA\Wireshark\plugins\"
   ```
2. Restart Wireshark or press `Ctrl + Shift + L`.

## Wireshark Filters & Verification:
- Filter all protocol traffic:
  ```
  legosync
  ```
- Filter only commands:
  ```
  legosync.type == "Client Command"
  ```
- Filter by room code:
  ```
  legosync.room == "R101"
  ```
- Filter by status code:
  ```
  legosync.status == 200
  ```
