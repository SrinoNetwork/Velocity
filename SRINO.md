# Srino Velocity fork

Upstream PaperMC/Velocity (`origin`, branch `dev/4.0.0`) plus Srino patches on `srino/dev`.
Update: `git fetch origin && git rebase <upstream release tag>`, then build and run the e2e below.
Build: `./gradlew shadowJar` -> `proxy/build/libs/velocity-proxy-<ver>-all.jar`.

## Patches

### Seamless server switch (`seamless-server-switch = true` in `[advanced]`)
1.21.4+ clients skip the `Reconfiguring` screen when the target server sends the same registries
the client already has.
- The proxy runs the target's configuration phase itself and holds back everything for the client
  (`ConfigSessionHandler`, SPECULATIVE). Known packs are answered with the client's last answer.
- At `FinishedUpdate` it compares a fingerprint (known packs, feature flags, every registry hashed
  with sorted NBT keys) with the client's (`SeamlessSwitchState`). Equal: the client gets the old
  pre-1.20.2 switch (JoinGame + Respawn) plus the held back play packets (tags, brand, ...).
  Different, or a cookie request / code of conduct / unknown config packet: normal reconfiguration,
  the held back packets are replayed (FALLBACK).
- The client keeps scoreboard objectives, teams and boss bars across that switch, so the proxy tracks
  what the backend created (`SetObjectivePacket`, `SetPlayerTeamPacket`, boss bars) and removes it.
- `PlayerConfigurationEvent` and friends do not fire for a skipped reconfiguration.
- Packet ids for the new play packets come from ViaVersion's `ClientboundPackets*` enums; add a
  mapping for every new Minecraft version.
- Test: `srino/e2e/seamless.mjs` (two local Papers + PicoLimbo + mineflayer bot, see the header).

### No loading screen (`seamless-no-loading-screen = true` in `[advanced]`, needs the switch above)
The 26.1 client opens `Loading terrain` on every JoinGame and every Respawn (even into the same
dimension, `ClientPacketListener.startWaitingForNewLevel`), so a switch without it sends neither.
- Only when the new backend's JoinGame has the client's entity id and the same spawn (dimension type,
  dimension key, flat, debug, sea level, hardcore); otherwise the switch above runs and the proxy
  logs `[seamless] X -> Y: loading screen (<reason>)`. Same entity id needs SparklySlimePaper
  `stable-player-entity-ids` (id = `0x40000000 | uuid hash`, galsever/SparklySlimePaper 5b14e6c2).
- The proxy peeks raw backend packets (`SeamlessSwitchState.trackClientbound`) for chunks, entities,
  the player's effects, self attributes and waypoints, and on the switch sends forget chunk, remove
  entities, remove effects, reset tracked self attributes (vanilla player default base values with
  0 modifiers, so transient modifiers like Nexo's `block_break_speed` `-1.0` do not stick when the
  new backend only syncs modified attributes), reset self `SynchedEntityData` flags (`index 0`
  shared flags and `index 8` living entity flags, clearing stuck `isUsingItem` / riptide), untrack
  waypoints, close container, stop sounds, stop rain, gamemode, death screen, limited crafting,
  debug info, view and simulation distance, camera as raw packets
  (`ClientPlaySessionHandler.doSwitchWithoutLoadingScreen`), and PlayerLoaded to the backend.
  Everything else (chunks, position, inventory, non-default attributes, abilities, health, time,
  border, difficulty, tab list) the new backend sends on join.
- `SeamlessSwitchState.onClientRespawn` clears all tracked client world state (chunks, entities,
  effects, waypoints, attributes) unconditionally, matching 1.20.5+ `ClientPacketListener.handleRespawn`.
- The tab list is cleared except the player's own entry: the client keeps its player, which caches
  that entry and reads its game mode from it (spectator noclip, the spectator head in F5). A removed
  and re-added own entry stays frozen at the old server's game mode (`VelocityTabList.clearAllExcept`).
- The client stops ticking its player while no chunk is loaded under it, so it waits in place until
  the new chunks arrive (no fall).
- Packet ids: `SeamlessPacketIds` (ViaVersion enums, 1.21.4 to 26.4.1, including `updateAttributes`,
  `setEntityData` and the built-in player attribute default table); add a column for every new
  Minecraft version (and update the attribute defaults if Mojang adds built-in attributes: ids are
  alphabetical, so a new one shifts all behind it, as in 26.2; with the 1.21.6 table a 26.2+ client
  got `movement_speed` 0.3 on backends that do not resend it, e.g. Pumpkin), older clients keep the
  loading screen.
- Test: `srino/e2e/seamless-noscreen.mjs` (two local SparklySlimePaper 26.1.2 + PicoLimbo + mineflayer
  26.1 bot, 58/58 on 2026-10-19).

### Same-type worlds (`seamless-same-type-worlds = true`, needs both options above)
For networks where every backend world has the same dimension type (Border: spawn, main levels and per player
worlds are all flat overworlds), the dimension key no longer blocks a switch without the loading screen.
- Switch: only dimension type, flat, debug, sea level and hardcore have to match; the client keeps the first
  world's key (F3 and compass targets show that one).
- A backend's own world change (Respawn with attributes kept, i.e. a teleport into another world, never a death
  respawn) into a world of the same type is not forwarded: the proxy forgets the old world's chunks, removes its
  entities and waypoints, stops sounds and rain, sets the gamemode (`ClientPlaySessionHandler.handleBackendWorldChange`).
  The backend sends the new world's chunks, position, border, time and spawn right after, like on a far teleport.
- Backends need the same player entity id (srinocore `sessions.stableEntityIds` or SparklySlimePaper).
- Measured with srinocore `demo/border-e2e` step `screens` (SEAMLESS=0 vs 1).

### Shared ViaProxy `INTERNAL` routing (`-Dvelocity.srino.viaProxyTargets` and `ProxyServer` API)
Opt-in handshake rewriting for backends fronted by a shared ViaProxy Deployment configured with
`wildcard-domain-handling: INTERNAL` (for example, MC 26.4 Minestom pods behind a single ViaProxy
service while Paper backends stay on 26.1.2).
- Register the backend in Velocity pointing at the shared ViaProxy address (e.g.
  `viaproxy.modes.svc.cluster.local:25565`) and configure a `ViaProxyRoute` for its server name via:
  - JVM property: `-Dvelocity.srino.viaProxyTargets=minestom-a=10.42.1.15:25565@26.4,minestom-b=10.42.2.20:25565@26.4`
  - Runtime API (e.g. from `SrinoProxy` reading NATS KV `instances`):
    `proxy.setViaProxyTarget(serverName, targetHostPort, targetProtocolVersion)`,
    `proxy.setViaProxyRoute(serverName, route)`, `proxy.clearViaProxyRoute(serverName)`.
- On login (`VelocityServerConnection.startHandshake`) and status ping (`PingSessionHandler.activated`),
  routed servers send `<playerVhost>\u0007<targetHost:port>\u0007<targetProtocolVersion>` in
  `HandshakePacket.serverAddress`. Unrouted servers (all Paper backends) are completely untouched.
- Works cleanly with `player-info-forwarding-mode = "modern"` (Modern forwarding carries player data
  in the `velocity:player_info` LoginPluginMessage, leaving `HandshakePacket.serverAddress` free).
- `ViaProxyRoute.formatHandshakeAddress` truncates `\u0007`, `\0`, and `?` from untrusted client
  hostnames to prevent target injection and keeps the formatted string within 255 characters for
  pre-26.4 client compatibility.
