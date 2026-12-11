# Get Off My Lawn ReServed

*Get Off My Lawn ReServed* is a take on the popular concept of player claims for Survival/Freebuild Fabric servers. 
This mod works fully server side (no client mod required!) while being compatible with major Fabric modpacks

This project is a fork [Get Off My Lawn by Draylar](https://github.com/Draylar/get-off-my-lawn), with focus on improving and building on top of the original.

This branch targets **Minecraft 26.4** and requires **Java 25**. Install Fabric Loader 0.20.1 or newer, Fabric API and Polymer on the server. The tested versions are Fabric API `0.169.1+26.4` and Polymer `0.19.0+26.4-rc-1`.

Back up the world before upgrading. Cardinal Components moves the older per-dimension claim files to `dimensions/<namespace>/<dimension>/data/cardinal-components/world.dat` during the world upgrade. Servers with custom permissions should check their grants against Fabric's Permission API. The mod uses identifiers such as `goml:command/admin` and `goml:claim_limit`.


# Video Showcase

* English: https://youtu.be/R9-PuMRbNEc

* Polish: https://youtu.be/1V8kh0h3NoU

# Getting started

To get started, you'll have to craft a *Claim Anchor*. Each anchor has a different (configurable by admin) claim radius; after placing one, a box around it will be formed. This box is yours!

* **Makeshift**, default radius of 10
* **Reinforced**, default radius of 25
* **Glistening**, default radius of 50
* **Crystal**, default radius of 75
* **Emeradic**, default radius of 125
* **Withered**, default radius of 200

To see claim areas, you'll have to craft a *Goggles of (Claim) Revealing*

When this item equipped in the helmet, mainhand or offhand slot, claim outlines become visible.

## [Recipes](recipes.md)

## Claim configuration:
To configure your claim, you can interact with the anchor block. A UI will appear that offers several configuration options:
- The player list can be used to add and remove access of players to your claim
- The Augment list, that can be used for checking and configuring active augments
- Claim maintenance, which shows payment status and provides nine storage slots for future payments

## Claim maintenance

By default, each non-admin claim consumes **one diamond every 30 minutes (36000 ticks)**. New claims and claims from older saves receive one full grace interval. Timing continues with unloaded claim chunks, pauses when the server stops ticking, and runs more slowly in real time at low TPS.

Open the anchor's maintenance menu to stock payments. The inventory opens only for owners or players in admin mode while the claim is protected. They can deposit and withdraw; trusted players do not receive storage access. New deposits must match the tier's configured payment item. Old items left after an upgrade or rule change can still be withdrawn.

The maintenance button and status icon show the payment item configured for the claim's tier.

If stock runs out at a deadline, the claim becomes overdue and loses protection and augment effects. Its boundaries, owners, settings, and inventory remain saved. An eligible player can **right-click the anchor while holding its configured payment item** to consume one item from the hand used to click. That player becomes the sole owner, previous player/group trust is cleared, and protection resumes for a full interval. Remaining stock transfers with the claim. An expired anchor keeps its menus closed and displays "This claim is expired, right click with {item name} to take ownership" when opened without payment. Successful payment opens maintenance storage for the new owner. Adding stock alone does not recover an overdue claim, and hoppers are not supported.

Payment eligibility follows new-claim placement rules, including claim limits and blacklists. If claims overlap, only an existing owner of the overdue claim may pay, and normal same-owner overlap rules must also allow it. The extra ownership requirement has no admin bypass. Other active claims still protect their areas.

Upgrading a non-overdue anchor to a non-exempt tier starts its full interval without an immediate charge and keeps the inventory. An upgrade does not clear overdue status. Breaking and replacing an anchor for another grace interval is an intended alternative that requires player interaction and leaves the land exposed during replacement. Genuine destruction drops stock once; removal with an unloaded anchor defers the stock drop until its chunk loads.

Add or customize this section in `config/getoffmylawn.json`:

```json
{
  "maintenance": {
    "makeshift":  { "cost": "minecraft:diamond", "period": 30 },
    "reinforced": { "cost": "minecraft:diamond", "period": 30 },
    "glistening": { "cost": "minecraft:diamond", "period": 30 },
    "crystal":    { "cost": "minecraft:diamond", "period": 30 },
    "emeradic":   { "cost": "minecraft:diamond", "period": 30 },
    "withered":   { "cost": "minecraft:diamond", "period": 30 }
  }
}
```

`cost` accepts a registered vanilla or modded item identifier, except air. `period` is a nonnegative integer in minutes; `0` exempts that tier. Admin anchors are always exempt. Missing entries use the defaults above. The config file must contain valid JSON.

Configuration validation also checks nested settings: augment switches must be JSON booleans, interaction whitelists must name registered blocks/entities, and blacklist boxes must contain six integer coordinates with ordered bounds. Tier radii must be between 1 and 32767. `claimAreaHeightMultiplier` must be positive and produce a height radius no greater than 32767 unless full-world-height protection is enabled; very small positive multipliers retain a minimum height radius of one block. `maxClaimsPerPlayer` accepts `-1` (unlimited) or a nonnegative integer, and `claimColorSource` accepts `location` or `player`.

`/goml admin reload` validates the entire candidate before activating it. A failed reload reports the error and preserves both the current settings and the submitted file. At startup, an invalid maintenance tier is exempt; an unreadable or malformed whole file falls back to default non-maintenance settings with every tier exempt. Existing invalid files are not overwritten.

Changing a period preserves the current countdown; changing the item affects the next payment. Exemption pauses saved state and restores effective protection without clearing overdue status. Re-enabling maintenance resumes that state. Claims first created while exempt receive their initial grace interval when enabled, even after a restart.

Both menu info cards refresh every 20 ticks. All durations show normal time followed by the exact tick count in gray, for example `30 min 0 sec (36000 ticks)`. Partial seconds round up in the normal-time countdown. The main card has four rows, in order: Position, Radius, Time Remaining, and protection status. Exempt claims show "Time Remaining: Exempt". The maintenance card shows the anchor tier, payment item, interval, remaining time, and protection status. Text in these menus has no italics. The maintenance entry button has no repeated detail text, and the main card shows the radius once. Claim information and the `goml:claim_status` placeholder report maintenance status. `goml:claim_info` includes status, and its templates can reference `${status}`. Inactive claims are omitted from BlueMap/Dynmap protected-area markers and return when protection resumes.

Stock and timers use the existing Cardinal Components world save, including while anchors are unloaded. Normal saves and restarts retain them; crash recovery uses the last successful save. Augment parent links also persist, and old saves with missing links recover from the claim's saved augment positions. Flight updates when ownership, trust, team membership, settings, or augment enablement changes while preserving other qualifying overlapping claims. Remaining protection defects are tracked in [Deferred upstream bugfixes](docs/deferred-upstream-bugfixes.md).

## Claim upgrades:
To upgrade your claim, place an Anchor Augment next to the core Claim Anchor. Anchor Augments available include:
- Ender Binding: Prevents Endermen from teleporting
- Villager Core: Prevents Zombies from damaging Villagers
- Greeter: MOTD to visitors
- Radar: Alerts online owners, trusted players, and trusted group members when a player without access enters. Alerts include the visitor's name, claim position, and dimension, and reach recipients anywhere on the server. Players in admin mode do not trigger alerts. Like other augments, Radar stops working when the claim is overdue or the augment is disabled.
- Angelic Aura: Regen to all players inside region
- Withering Seal: Prevents wither status effect
- Force Field: non-whitelisted players get launched out of the claim
- Heaven's Wings: flight
- Lake Spirit's Grace: water breathing, water sight, and better breathing
- Chaos Zone: Strength to all players inside region
- PvP Arena: Allows changing pvp state in claim
- Explosion Controller: Allows toggling explosion protection

## Config:
The config file is `./config/getoffmylawn.json`. Reload it with `/goml admin reload` in chat or `goml admin reload` in the server console.

The console also supports `goml admin updateallclaims` and `goml admin escape <player>`. Commands that require a player, such as `goml admin general`, return Minecraft's “A player is required to run this command here” error.

```json5
{
  "makeshiftRadius": 10,                // Radius of makeshift claim
  "reinforcedRadius": 25,               // Radius of reinforced claim
  "glisteningRadius": 50,               // Radius of glistening claim
  "crystalRadius": 75,                  // Radius of crystal claim
  "emeradicRadius": 125,                // Radius of emeradic claim
  "witheredRadius": 200,                // Radius of withered claim
  "claimProtectsFullWorldHeight": false,// Makes claim protect area from bottom of the world to top
  "dimensionBlacklist": [               // Allows to blacklist specific dimensions
    "example:dim"
  ],             
  "regionBlacklist": {                  // Allows to blacklist specific regions
    "example:dim": [
      {
        x1: -200,
        y1: -64,
        z1: -200,
        x2: 200,
        y2: 512,
        z2: 200,
      }
    ]
  },
  "enabledAugments": {                  // Allows to enable/disable augments per their id
    "goml:lake_spirit_grace": true,
    "goml:angelic_aura": true,
    "goml:greeter": true,
    "goml:radar": true,
    "goml:force_field": true,
    "goml:village_core": true,
    "goml:withering_seal": true,
    "goml:ender_binding": true,
    "goml:heaven_wings": true,
    "goml:chaos_zone": true
  },
  "allowedBlockInteraction": [          // Allows to interact with specific blocks in claim
    "somemod:store"
  ],
  "allowedEntityInteraction": [         // Allows to interact with specific entities in claim
    "minecraft:villager"
  ],
  "messagePrefix": "<dark_gray>[<#a1ff59>GOML</color>]", // Default prefix used in messages
  "placeholderNoClaimInfo": "<gray><italic>Wilderness",
  "placeholderNoClaimOwners": "<gray><italic>Nobody",
  "placeholderNoClaimTrusted": "<gray><italic>Nobody",
  "placeholderClaimCanBuildInfo": "${owners} <gray>(<green>${anchor}</green>)",
  "placeholderClaimCantBuildInfo": "${owners} <gray>(<red>${anchor}</red>)",
  "claimColorSource": "location"        // either "location" or "player" - "location" will chose the color based on the location of the claim (hash of coordinates), "player" will chose the color based on the owner of the claim (hash of UUID).
}
```


## Building and testing

Use JDK 25 and run `./gradlew build`. Install `build/libs/goml-1.23.0+26.4.jar` in the server’s `mods` directory.

The build includes server-side Fabric GameTests for maintenance payments, save/load, takeover, inventory interactions, stale menus, upgrades, flight expiration, deferred drops, augment persistence and cleanup, permission/settings reconciliation, Radar notifications, matching protection/map bounds, nested configuration validation, restored team trust, and all 24 survival crafting recipes. Run `./gradlew runGameTest` to run the game tests separately. Test code lives in `src/gametest` and is not packaged in the production mod.

Run `./gradlew runDedicatedServerTest` to test the packaged JAR on a dedicated Fabric server. The test writes `eula=true` and creates a fresh world under `build/run/dedicatedServerTest`. It binds to loopback, checks console commands, saves, stops, and restarts the same world. It verifies that a claim in an unloaded chunk retains its bounds, owners, trust, Radar, maintenance stock, and countdown, and that pending drops survive. CI runs `./gradlew build runDedicatedServerTest` before publishing.

Client login, presentation, and installed BlueMap/Dynmap integrations still need manual gameplay checks. The maintenance design and validation notes are in [the design document](docs/claim-maintenance-design.md).

## License
*Get Off My Lawn ReServed* is available under the MIT license. The project, code, and assets found in this repository are available for free public use (as long as credited).
