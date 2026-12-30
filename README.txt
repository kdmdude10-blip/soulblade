Soulblade - Fabric, Minecraft 1.21.11

ENERGY (percent, no upper limit)
  Kills: farm animals +2, hostile mobs +4, hoglins/piglins +3, endermen +5.
  Passive recovery (no limit): +2 every 5 s normally, +2 every 1 s after standing still for 5 s,
  and +2 every 0.25 s while sleeping in a bed.
  The energy panel is in the top right and only shows while you hold the sword. The white tick marks the 10 energy you need to start charging.
  /soulenergy unlimited    toggles infinite energy for you
  /soulenergy fill         brings you up to 100%
  /soulenergy add <n>      adds n percent (negative removes)

THE SLASH (gold cleave) - controlled by how long you hold right click
  Every 0.5 s you hold adds 2 hearts of damage and 5 blocks of range:
     1 s = 4 hearts / 5 blocks      1.5 s = 6 hearts / 10 blocks      2 s = 8 hearts / 15 blocks
     ...                            5 s = 20 hearts / 45 blocks
  You can keep holding past 5 s for even more, as long as your energy can pay for it.
  A shot costs 1.5 energy per heart (4 hearts = 6, 20 hearts = 30). A quick tap = 1 heart.
  The slash breaks blocks it passes through (not bedrock) and flies through water.
  DRAW THE SLASH: hold G with the sword in your hand and draw ANY shape with the mouse (a line, a curve, a zigzag,
  an X, a wave...). Let go of G to lock it in. The slash then flies out in the shape you drew, as big as your charge allows.
  Your cursor is freed while you draw, so the camera doesn't move. The shape is saved until you draw a new one.
  You can bind the draw key to a mouse button in Controls.
  FAST CHARGE: hold mouse button 4 (the side button) while charging and the hold time runs twice as fast.
  You can rebind it under Controls -> Soulblade.
  BREAKING BLOCKS: once the slash hits for 8 hearts (a 2 second hold) it breaks the blocks it passes through.
  Weaker slashes break nothing. Cut blocks drop nothing and grow back after 10 minutes (chests and other containers are never cut). Every block it breaks takes a little energy (0.01 for normal blocks like dirt or stone, 0.04 for very tough ones like obsidian).
  When you run out of energy it keeps flying and hurting things but stops breaking blocks.
  Bedrock and the Soul Forge are never broken. Unlimited mode breaks blocks for free.
  The slash is a solid blade in the shape you drew: a gold shell that glows brighter toward the front
  with a white-hot core, thickest in the middle and thin at the tips. Your drawing is smoothed into a clean curve.

BLACK KIMONO
  Worn on the chest it doubles natural energy recovery (+4 instead of +2). The Black Hakama (legs) is the matching
  bottom half. Crafting table:
     Kimono = chestplate shape of Black Wool, with White Wool in the very centre
     Hakama = leggings shape of Black Wool, with White Wool in the top middle

SERAPH'S GRACE (the healing sword)
  Right click a player with it to select / unselect them. Right click the air to heal everyone you have selected
  who is within 24 blocks (6 hearts each, 20 energy per player, cooldown 15 s). Sneak + right click the air to
  select yourself. Healing also restores hunger and removes harmful potion effects. A panel in the top right shows your energy,
  the cooldown and who is selected. /healsword list shows who is selected, /healsword clear unselects everyone.
  Parts are made at a crafting table:
     Seraph Steel = Quartz on top and bottom, Glistering Melon Slice in the middle, Iron Ingot on each side
     Seraph Hilt  = Gold Ingot, Blue Wool, Gold Ingot in a row, with a Stick under the wool
  The sword itself is made ONLY on the Soul Forge: Golden Apple + Seraph Steel + Seraph Hilt.

BOSS: THE ASHEN SWORDMASTER
  Survival: right click the Soul Forge with a Wither Skeleton Skull. Creative: /soulboss summon (/soulboss remove).
  It has 150 hearts and fires slashes after a 1 second warning. Below half health it attacks faster, throws crossed
  slashes and flash-steps behind you. Reward: Nether Star, Dragonforged Steel, Wyrmhide Grip, 3 Golden Apples,
  and +100 energy for everyone nearby.

COMPANION (Yuki)
  /companion summon and /companion dismiss. Follows you and heals 2 hearts every 5 s when you're hurt (also clears
  harmful effects). Say "Yuki" in chat to talk; "Yuki stay", "Yuki follow", "Yuki heal me". Right click to greet,
  sneak + right click to stay/follow. Edit config/soulblade-companion.txt to change the name and answers.

FLASH STEP
  Unlocks once you've had either sword, and stays unlocked even if you die.
  Press R to dash up to 8 blocks the way you're facing. Costs 5 energy, 2 s cooldown, stops at walls.
  Rebind it under Controls -> Soulblade.

COMPANION BEHAVIOUR
  She finds routes around obstacles and digs through when the detour is long (dug blocks grow back after 10 min).
  "Yuki stop breaking" / "Yuki you can break". She targets what's attacking you first and heals faster when you're low.
  Orders: "Yuki run north 15", "Yuki go there" (where you look), "Yuki attack", "Yuki follow", "Yuki stay", "Yuki flash step" (to you), "Yuki flash north".
  She sprints to keep up and flash steps when she is far behind.
  On her own she chases monsters, explores a little, and gets jealous of villagers, pets and other players.

REAL AI FOR THE COMPANION
  Summon her once and say something: config/soulblade-ai.txt is created. Put your OpenRouter key after api_key:.
  Never upload that file. She remembers things in config/soulblade-memory-<id>.txt.
  Voice: open chat (T) and press Win+H to dictate. Ctrl+B switches the Narrator so her replies are read aloud.

MAKING THE SWORD (the Soul Forge)
  1) Craft the parts at a crafting table:
     Dragonforged Steel  = Diamond + 2 Amethyst Shard + Glowstone Dust (shapeless)
     Wyrmhide Grip = Blaze Rod + Black Wool + Amethyst Shard + Iron Ingot (shapeless)
  2) Craft the Soul Forge: Anvil in the middle, 3 Diamonds on top, 3 Obsidian on the bottom.
  3) Place it and right click it with a Nether Star, Dragonforged Steel and Wyrmhide Grip (one at a time).
     Each part floats above it. When all three are there, the sword is forged into your inventory.
     Sneak + right click with an empty hand to take the parts back.

BUILD ON GITHUB
  Upload this folder's files to your repo, open the Actions tab, wait for the green check,
  download "Artifacts" and use soulblade-1.0.0.jar. (Build uses Java 25, already set up.)
