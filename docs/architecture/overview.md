# System Architecture

## Project
LEGOSYNC - Collaborative Group Lego Building Application

## Architecture Style
Client-Server (protocol: LEGOSYNC/1.0, see `docs/protocol/specification.md`)

## Main Components

- Server (`server`): Manages rooms, connected clients and step progress.
- Client (`client`): Discovers the server, joins a room and receives its PDF slice.
- Protocol (`protocol`): Text commands and responses, with optional binary PDF payload.
- Workload (`workload`): Pre-computed division plans for 1 to 5 builders.
- PDF (`pdf`): Slices the instruction manual into one sub-PDF per builder slot.
- Dashboard (`server/DashboardServer`): HTTP API used by the React frontend.

## Communication

- UDP (port 9001): Server discovery within the local network.
- TCP (port 9000): Room control, step progress and PDF slice transfer.
- HTTP: Dashboard API for the React frontend.

## Current Design Principles

- Keep the implementation simple.
- Use explicit, deterministic distribution rules (plans are pre-computed before launch).
- Maintain independent progress for each client.
- Transfer a pre-sliced sub-PDF to each builder.
