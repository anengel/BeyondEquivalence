<img src="src/main/resources/beyondemc.png" width="96" align="right" alt="Beyond Equivalence">

# Beyond Equivalence

**Keep a chest stocked with hoppers.** Give a Beyond Dimensions network iron and planks, and it can craft chests, turn them into hoppers and send them to a remote container. Short on iron? The network can spend shared ProjectE EMC to cover the difference.

[简体中文](README.md) · [Illustrated walkthrough](docs/play.en.md) · [Release 0.9.3](https://github.com/anengel/BeyondEquivalence/releases/tag/v0.9.3) · [Report a problem](https://github.com/anengel/BeyondEquivalence/issues)

![A hopper plan with three iron ingots in stock and two paid for with EMC](docs/images/craft.png)

In this example the network spends 512 EMC on two missing ingots and crafts the chest from two logs. The final hopper always goes through a crafting recipe.

## 0.9.3 · Supply and collect through one pipe

Send prediction matrices to a Simulation Chamber and collect its products on the same line. Configure the device ports at each end. Straight pipes, bends, branches and loops carry traffic both ways. Each direction has its own port allowance and both share the line limit.

[Connect a station and a Simulation Chamber](docs/play.en.md#logistics)

## 0.9.2 · Inventory samples and automatic pipe filters

Drag an item from your inventory or hotbar into a station or pipe filter. Station lists now expand in pages of 27. Set each machine's insertion whitelist, then select **跟随送入** on the source pipe. A shared station can supply physical stock with **跟随·实物** or use **跟随+EMC** to cover shortages.

[Set up inventory samples and automatic extraction](docs/play.en.md#logistics)

## 0.9.1 · Pipe ports and shared station settings

Right-click the arm touching a machine to edit its port. Click the pipe center or an arm between pipes for the line overview. New station connections can share the adjacent station face. Existing ports keep their rules until you choose Share and confirm. FE inputs can flag a paused supply station or a missing source on the same color.

[Connect a machine and troubleshoot FE delivery](docs/play.en.md#logistics)

## 0.9.0 · Dimensional Necklace

This branch now targets **Beyond Dimensions 0.9.0**. The knowledge and crafting actions sit on the native storage rail. With Curios installed, craft a Dimensional Necklace using string, gold, an ender pearl and a diamond. Equip it in the necklace slot and press **semicolon** to manage accessories, retrieve physical items or confirm an EMC purchase. The necklace can replenish its own totem slot. Accessories and The Aether are optional.

[Recipe, gameplay screenshots and test results in Chinese](docs/chain.md)

## Pick a build for your version of Beyond Dimensions

Use **Minecraft 1.21.1**, **Java 21**, **NeoForge** (built against 21.1.249) and [ProjectE 1.1.0](https://www.curseforge.com/minecraft/mc-mods/projecte/files/6611984). Check the installed Beyond Dimensions version first.

| Beyond Dimensions | Beyond Equivalence download | Additional requirements |
| --- | --- | --- |
| [0.9.0](https://www.curseforge.com/minecraft/mc-mods/beyond-dimensions/files/10371830) | [bd0.9.0 · 0.9.3](https://github.com/anengel/BeyondEquivalence/releases/download/v0.9.3/beyondequivalence-1.21.1-neoforge-bd0.9.0-0.9.3.jar) | [CompixelUI 0.3.1](https://github.com/Frostbite-time/CompixelUI/releases/tag/v0.3.1) + [Kotlin for Forge](https://www.curseforge.com/minecraft/mc-mods/kotlin-for-forge/files/9641139) |
| [0.7.30](https://www.curseforge.com/minecraft/mc-mods/beyond-dimensions/files/8812500) | [bd0.7.30 · 0.8.1 (legacy)](https://github.com/anengel/BeyondEquivalence/releases/download/v0.8.1/beyondequivalence-1.21.1-neoforge-bd0.7.30-0.8.1.jar) | — |

Install matching files on both client and server. Dependencies are separate downloads. **Upgrading?** Back up the world and configuration, stop the game and server, then replace the previous JAR. Registry names and configuration paths are unchanged. [Removal precautions](docs/play.en.md#upgrade)

## First three things to try

1. Deposit an ordinary ingot with a positive EMC value. Check the network guide and take it back. Each network learns independently of player transmutation tables.
2. Have a manager set iron ingots and planks to physical storage. Deposit five ingots and eight planks. Search for `minecraft:hopper` in the crafting tab or drag it in from JEI. Inspect the dependency tree and order one.
3. Switch to restocking. Set the trigger to 16 and target to 64. At 16 nothing happens. At 15 the network starts making the missing 49, in batches if needed.

![A station with independent rules for each face](docs/images/station.png)

[Set up a station and a remote chest](docs/play.en.md#logistics) · [Protect an EMC reserve and configure JEI, Create, AE2 and RS](docs/play.en.md#access) · [Troubleshooting](docs/play.en.md#help)

Worktable recipes up to 3×3 are supported. Smelting and processing still need machines. JEI, Create, Mekanism, AE2 and RS are optional. Screenshots show a separate Chinese-language test client.

Anengel · [MIT](LICENSE) · [Development notes and tests in Chinese](docs/README.md)
