# AgriFinder 0.1.0+1.20.1 — server/core work in progress

Forge 1.20.1 / Forge 47.4.0 / Java 17 project. Client sources/assets are not included because none were provided in the current conversation; this project is intended to merge with the separately maintained client.

## Implemented in this revision
- ForgeGradle scaffold, mod metadata, item/config and SimpleChannel packet wrappers for the eight C2S and six S2C contract types.
- Bounded scan of loaded chunks with grouped block results and dynamic heuristics (vanilla IDs, Forge/Minecraft block tags, and modded registry path names).
- Datapack loot-table indexing by item ID, isolated parsing failures, rough source-family/chance estimates, and reload invalidation. Includes explicit best-effort gold ingot source hints.
- Structure registry listing with category/mod/icon hints.
- Teleport permission gate, safe landing checks, bounded attempts/status messages, nearby teleport, sampled biome teleport, structure lookup attempt, source routing and cancellation acknowledgement.

## Honest limitations / not certified complete
- This archive has **not been compiled or boot-tested**. Client packet field contracts are based on the written spec only.
- Loot chances are heuristic estimates; loot conditions, pools, rolls, functions and nested loot-table references are not evaluated as Minecraft's loot engine would evaluate them. Gold ingot mob-source hints are illustrative and are not proof of a direct vanilla ingot drop.
- Villager trade coverage is minimal (emerald-related placeholder entries), not a complete enumeration of profession/level offers. Plant seasons are not derived from a universal Minecraft API; season output is empty and wild-biome mapping is heuristic.
- Structure registry entries are listed, but distance/direction remain unknown. The structure teleport uses the vanilla nearest-map-structure API through a structure tag key; exact structure IDs are not generally tags, so many requests will fail safely. It does not inspect unopened chest contents or verify mob/villager/fishing/archaeology sources after arrival.
- Biome teleport samples candidate coordinates rather than performing a complete `findClosestBiome3d` search. A successful arrival means the surface biome matched a heuristic, not that the target was found; results state this distinction.
- Cancellation is best-effort acknowledgement; searches are bounded/synchronous rather than cooperatively cancellable. Chunk generation/loading and <=25-chunk landing limits have not been comprehensively enforced.
- Client source and resources are intentionally absent. Gradle wrapper is omitted per request.
