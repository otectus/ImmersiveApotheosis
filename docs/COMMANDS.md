# Commands & Permissions

Operators with permission level 2 can use these commands. Give positions as x y z in the current dimension. Inspect before releasing.

| Command | Purpose |
|---|---|
| `/immersiveapotheosis report` | Check versions, active bridges, jewelry and recipe information, station policy and live counters |
| `/immersiveapotheosis inspect <pos>` | Read diagnostics for a loaded host without printing raw item data or seeds |
| `/immersiveapotheosis release <pos>` | Interrupt a live session or run orphan recovery. This can settle a paid job. It cannot undo the purchase or automatically clear quarantine |

These commands do not force-load chunks. For a fault, preserve the save and logs and investigate on a copy before making further changes.

## Permission nodes

Immersive Apotheosis registers one NeoForge `PermissionNode<Boolean>` during `PermissionGatherEvent.Nodes` (compatible with LuckPerms, FTB Ranks, and other NeoForge `PermissionAPI` providers):

| Node | Type | Default | Config gate | Effect |
|---|---|---|---|---|
| `immersive_apotheosis.bypass_performances` | `Boolean` | `false` (no players) | `stations.allowPermissionBypass` (default `true`) | Authorized players can skip work gestures after confirming a valid job |

> [!TIP]
> To disable permission-based bypassing globally on a server without editing LuckPerms/rank groups, set `stations.allowPermissionBypass = false` in `<world>/serverconfig/immersive_apotheosis-server.toml`. Creative-mode instant crafting is controlled separately by `stations.creativeBypass` (default `false`).
