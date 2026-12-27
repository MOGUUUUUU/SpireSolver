# 纯数值求解预览版 · 原版入口与缺口

**早期预览快照 · 2026-12-27**。下文保留预览版的迁移缺口。当前版本见[原版差分与搜索实测](benchmarks/vanilla.md)。

本页按预览版源码静态盘点数值求解入口。分母沿用[原版注册清单](numeric-coverage.md)中的本机一代 `desktop-1.0.jar`（SHA-256 前八位 `CFAD868A`）。原清单可用于查找中文名与 ID，预览版的入口状态以本页为准。

一个 ID 或类有映射，表示源码里存在相应的处理分支。实际能否导入取决于整副牌、能力、物品、怪物组合、当前动作和随机流。下列数字不能换算成战斗覆盖率、胜率或最优率。本次盘点未运行性能基准。

| 对象 | 原版分母 | 多回合 | 只在单回合收尾新增 | 合并后 | 仍缺 |
|---|---:|---:|---:|---:|---:|
| 卡牌 ID，含被动状态 | 370 | 103 | 4 | 107 | 263 |
| 遗物，按允许携带统计 | 178 | 48 | 0 | 48 | 130 |
| 药水，按可主动使用统计 | 42 | 13 | 0 | 13 | 29 |
| 敌人类，含条件分支和分裂 | 66 | 23 | 1 | 24 | 42 |

多回合指 [NativeTactics](../src/main/java/sts1solver/search/NativeTactics.java) 导入后，普通战斗或史莱姆分裂战可以继续推演后续回合。普通入口已经包含手牌顺序规划。单回合收尾指普通导入失败后尝试的 [RecoverySnapshot](../src/main/java/sts1solver/search/RecoverySnapshot.java)，只检查本回合能否直接获胜。两个入口重复的条目只计一次。

## 卡牌

以 `CardLibrary.initialize` 注册的唯一 ID 计数，升级不新增 ID，四职业的打击和防御分别计数。按 [NativeTactics.kind](../src/main/java/sts1solver/search/NativeTactics.java) 和 [SimpleCards.kind](../src/main/java/sts1solver/fast/SimpleCards.java) 统计普通映射，再按 [PhaseKernel.supports](../src/main/java/sts1solver/fast/PhaseKernel.java) 核对分裂白名单。分裂的 56 个 ID 全部包含在普通入口里。

| 注册分组 | 总数 | 普通映射 | 普通可主动打出 | 分裂映射 | 收尾接纳 | 收尾独有 | 全部入口均缺 |
|---|---:|---:|---:|---:|---:|---:|---:|
| 铁甲战士 | 75 | 23 | 23 | 19 | 9 | 3 | 49 |
| 静默猎手 | 75 | 28 | 28 | 14 | 0 | 0 | 47 |
| 故障机器人 | 75 | 18 | 18 | 7 | 0 | 0 | 57 |
| 观者 | 75 | 13 | 13 | 4 | 0 | 0 | 62 |
| 常规无色 | 35 | 10 | 10 | 5 | 1 | 1 | 24 |
| 特殊无色 | 4 | 0 | 0 | 0 | 0 | 0 | 4 |
| 临时牌 | 9 | 2 | 2 | 0 | 0 | 0 | 7 |
| 状态牌 | 5 | 4 | 1 | 3 | 3 | 0 | 1 |
| 许愿选项 | 3 | 0 | 0 | 0 | 0 | 0 | 3 |
| 诅咒 | 14 | 5 | 0 | 4 | 1 | 0 | 9 |
| 合计 | 370 | 103 | 95 | 56 | 14 | 4 | 263 |

普通多回合还有 **267** 个 ID 未映射。103 个映射里有 95 个能主动打出。其余 8 个中，`Dazed`、`Clumsy`、`AscendersBane` 跟踪虚无离场，`Wound`、`Writhe`、`Injury` 只占牌位，`Burn` 与 `Decay` 在回合结束时扣格挡或生命。分裂入口包含前 6 个被动 ID，只有 50 个可主动打出。加入收尾特例后，可主动打出的 ID 合计 99 个。

### 相对原清单的新增入口

| 范围 | 新增 ID | 机制 |
|---|---|---|
| 铁甲战士 | `Dropkick`、`Heavy Blade` | 易伤时返能抽牌，力量倍率 |
| 静默猎手 | `Heel Hook`、`Outmaneuver`、`Prepared`、`Terror` | 虚弱时返能抽牌，下回合加能，选牌弃牌，易伤与消耗 |
| 故障机器人 | `Compile Driver`、`Go for the Eyes` | 按非空球种类抽牌，攻击意图触发虚弱 |
| 观者 | `FearNoEvil`、`Indignation` | 攻击意图触发平静，愤怒与群体易伤 |
| 常规无色 | `Blind`、`Forethought`、`Madness`、`Purity`、`Trip` | 单体或群体减益，置底与费用变化，选牌消耗 |
| 仅自动结算 | `Burn`、`Decay` | 由手牌顺序内核处理回合末伤害 |
| 仅单回合收尾 | `Feed`、`Flex`、`Reaper`、`Bandage Up` | 击杀加上限，临时力量，按实际扣血回复，固定回复 |

普通映射从 86 个增加到 103 个。[HandOrderKernel](../src/main/java/sts1solver/fast/HandOrderKernel.java) 处理选牌、手牌位置变化和费用变体。当前普通导入最多 10 张手牌，手牌、抽牌堆、弃牌堆合计最多 32 张，牌面编码最多 15 种，包含升级差异和需要预留的衍生牌。费用变化及选牌状态另有导入限制。运行时创建但未注册的选项不计入 370 个 ID。

<details>
<summary>查看普通多回合的 103 个 ID 与分裂子集</summary>

**铁甲战士（23）**

- 普通和分裂都识别 `Anger`、`Bash`、`Bludgeon`、`Body Slam`、`Cleave`、`Clothesline`、`Defend_R`、`Impervious`、`Inflame`、`Iron Wave`、`Pommel Strike`、`Pummel`、`Seeing Red`、`Shrug It Off`、`Strike_R`、`Sword Boomerang`、`Thunderclap`、`Twin Strike`、`Uppercut`
- 仅普通多回合识别 `Dropkick`、`Heavy Blade`、`Intimidate`、`Shockwave`

**静默猎手（28）**

- 普通和分裂都识别 `Backflip`、`Backstab`、`Dagger Spray`、`Dash`、`Defend_G`、`Deflect`、`Die Die Die`、`Leg Sweep`、`Neutralize`、`Quick Slash`、`Riddle With Holes`、`Slice`、`Strike_G`、`Sucker Punch`
- 仅普通多回合识别 `Bane`、`Blade Dance`、`Catalyst`、`Cloak And Dagger`、`Dagger Throw`、`Deadly Poison`、`Flying Knee`、`Footwork`、`Heel Hook`、`Outmaneuver`、`Poisoned Stab`、`Prepared`、`Survivor`、`Terror`

**故障机器人（18）**

- 普通和分裂都识别 `Beam Cell`、`Defend_B`、`Leap`、`Rip and Tear`、`Skim`、`Strike_B`、`Sweeping Beam`
- 仅普通多回合识别 `Ball Lightning`、`Barrage`、`Cold Snap`、`Compile Driver`、`Conserve Battery`、`Coolheaded`、`Defragment`、`Dualcast`、`Glacier`、`Go for the Eyes`、`Zap`

**观者（13）**

- 普通和分裂都识别 `Consecrate`、`Defend_P`、`Strike_P`、`WheelKick`
- 仅普通多回合识别 `BowlingBash`、`EmptyBody`、`EmptyFist`、`EmptyMind`、`Eruption`、`FearNoEvil`、`Indignation`、`JustLucky`、`Vigilance`

**常规无色（10）**

- 普通和分裂都识别 `Dramatic Entrance`、`Finesse`、`Flash of Steel`、`Good Instincts`、`Swift Strike`
- 仅普通多回合识别 `Blind`、`Forethought`、`Madness`、`Purity`、`Trip`

**临时牌（2）**

- 仅普通多回合识别 `Miracle`、`Shiv`

**状态牌（4）**

- 普通和分裂都识别 `Dazed`、`Slimed`、`Wound`
- 仅普通多回合识别 `Burn`

**诅咒（5）**

- 普通和分裂都识别 `AscendersBane`、`Clumsy`、`Injury`、`Writhe`
- 仅普通多回合识别 `Decay`

</details>

<details>
<summary>查看所有入口仍缺的 263 个原版卡牌 ID</summary>

**铁甲战士（49）**

- `Armaments`、`Barricade`、`Battle Trance`、`Berserk`、`Blood for Blood`、`Bloodletting`、`Brutality`、`Burning Pact`
- `Carnage`、`Clash`、`Combust`、`Corruption`、`Dark Embrace`、`Demon Form`、`Disarm`、`Double Tap`
- `Dual Wield`、`Entrench`、`Evolve`、`Exhume`、`Feel No Pain`、`Fiend Fire`、`Fire Breathing`、`Flame Barrier`
- `Ghostly Armor`、`Havoc`、`Headbutt`、`Hemokinesis`、`Immolate`、`Infernal Blade`、`Juggernaut`、`Limit Break`
- `Metallicize`、`Offering`、`Perfected Strike`、`Power Through`、`Rage`、`Rampage`、`Reckless Charge`、`Rupture`
- `Searing Blow`、`Second Wind`、`Sentinel`、`Sever Soul`、`Spot Weakness`、`True Grit`、`Warcry`、`Whirlwind`
- `Wild Strike`

**静默猎手（47）**

- `Accuracy`、`Acrobatics`、`Adrenaline`、`After Image`、`Venomology`、`All Out Attack`、`A Thousand Cuts`、`Blur`
- `Bouncing Flask`、`Bullet Time`、`Burst`、`Calculated Gamble`、`Caltrops`、`Choke`、`Concentrate`、`Corpse Explosion`
- `Crippling Poison`、`Distraction`、`Dodge and Roll`、`Doppelganger`、`Endless Agony`、`Envenom`、`Escape Plan`、`Eviscerate`
- `Expertise`、`Finisher`、`Flechettes`、`Glass Knife`、`Grand Finale`、`Infinite Blades`、`Malaise`、`Masterful Stab`
- `Night Terror`、`Noxious Fumes`、`Phantasmal Killer`、`PiercingWail`、`Predator`、`Reflex`、`Setup`、`Skewer`
- `Storm of Steel`、`Tactician`、`Tools of the Trade`、`Underhanded Strike`、`Unload`、`Well Laid Plans`、`Wraith Form v2`

**故障机器人（57）**

- `Aggregate`、`All For One`、`Amplify`、`Auto Shields`、`Biased Cognition`、`Blizzard`、`BootSequence`、`Buffer`
- `Capacitor`、`Chaos`、`Chill`、`Gash`、`Consume`、`Core Surge`、`Creative AI`、`Darkness`
- `Doom and Gloom`、`Double Energy`、`Echo Form`、`Electrodynamics`、`Fission`、`Force Field`、`FTL`、`Fusion`
- `Genetic Algorithm`、`Heatsinks`、`Hello World`、`Hologram`、`Hyperbeam`、`Lockon`、`Loop`、`Machine Learning`
- `Melter`、`Meteor Strike`、`Multi-Cast`、`Steam Power`、`Rainbow`、`Reboot`、`Rebound`、`Redo`
- `Recycle`、`Reinforced Body`、`Reprogram`、`Scrape`、`Seek`、`Self Repair`、`Stack`、`Static Discharge`
- `Steam`、`Storm`、`Streamline`、`Sunder`、`Tempest`、`Thunder Strike`、`Turbo`、`Undo`
- `White Noise`

**观者（62）**

- `Alpha`、`BattleHymn`、`Blasphemy`、`Brilliance`、`CarveReality`、`Collect`、`Conclude`、`ConjureBlade`
- `Crescendo`、`CrushJoints`、`CutThroughFate`、`DeceiveReality`、`DeusExMachina`、`DevaForm`、`Devotion`、`Establishment`
- `Evaluate`、`Fasting2`、`FlurryOfBlows`、`FlyingSleeves`、`FollowUp`、`ForeignInfluence`、`Wireheading`、`Halt`
- `InnerPeace`、`Judgement`、`LessonLearned`、`LikeWater`、`MasterReality`、`Meditate`、`MentalFortress`、`Nirvana`
- `Omniscience`、`Perseverance`、`Pray`、`PathToVictory`、`Prostrate`、`Protect`、`Ragnarok`、`ReachHeaven`
- `Adaptation`、`Sanctity`、`SandsOfTime`、`SashWhip`、`Scrawl`、`SignatureMove`、`Vengeance`、`SpiritShield`
- `Study`、`Swivel`、`TalkToTheHand`、`Tantrum`、`ThirdEye`、`ClearTheMind`、`Vault`、`Wallop`
- `WaveOfTheHand`、`Weave`、`WindmillStrike`、`Wish`、`Worship`、`WreathOfFlame`

**常规无色（24）**

- `Apotheosis`、`Chrysalis`、`Dark Shackles`、`Deep Breath`、`Discovery`、`Enlightenment`、`HandOfGreed`、`Impatience`
- `Jack Of All Trades`、`Magnetism`、`Master of Strategy`、`Mayhem`、`Metamorphosis`、`Mind Blast`、`Panacea`、`Panache`
- `PanicButton`、`Sadistic Nature`、`Secret Technique`、`Secret Weapon`、`The Bomb`、`Thinking Ahead`、`Transmutation`、`Violence`

**特殊无色（4）**

- `Ghostly`、`Bite`、`J.A.X.`、`RitualDagger`

**临时牌（7）**

- `Beta`、`Insight`、`Omega`、`Safety`、`Smite`、`ThroughViolence`、`Expunger`

**状态牌（1）**

- `Void`

**许愿选项（3）**

- `BecomeAlmighty`、`FameAndFortune`、`LiveForever`

**诅咒（9）**

- `CurseOfTheBell`、`Doubt`、`Necronomicurse`、`Normality`、`Pain`、`Parasite`、`Pride`、`Regret`
- `Shame`

</details>

### 单回合收尾的边界

[RecoveryFinish](../src/main/java/sts1solver/fast/RecoveryFinish.java) 只枚举当前手牌里的 9 种可用牌。除了 4 种独有牌，还能打出 `Strike_R`、`Anger`、`Iron Wave`、`Bash`、`Cleave`。另外 5 种 `Defend_R`、`AscendersBane`、`Wound`、`Dazed`、`Slimed` 可存在于牌堆中，但收尾搜索不会打出它们。

该路径要求铁甲战士处于中立姿态，无玩家能力、充能球、待执行动作或选牌。只尝试能回复生命、提高生命上限，或持有涅奥的悲恸且多个敌人均为 1 血无格挡的局面。它不抽牌、不洗牌、不进入敌人回合，也不喝药。回复上界会考虑仍可获得的回复牌，死亡收割只计算实际扣除的生命，狂宴要求完成击杀。最多生成 24,000 个候选。只有达到生命值上界的胜局能进入原生复核，没有找到这样的路线不能证明无解。

## 遗物

沿用 `RelicLibrary.initialize` 中的 178 个注册条目。[passiveRelic](../src/main/java/sts1solver/search/NativeTactics.java) 按 ID 放行 16 个。[PassiveInventory.OUTSIDE](../src/main/java/sts1solver/search/PassiveInventory.java) 按具体类放行 30 个已注册遗物。另有 `Circlet`、`RedCirclet` 两个未注册的类，未纳入分母。

这 46 个条目允许读取已生效的状态或携带战斗外物品。另有两件具有战斗内规则，合计 48 个注册遗物可有条件导入。燃烧之血的战后回血不计入最后一个战斗动作的生命值。收尾只允许 `BurningBlood` 和 `NeowsLament` 两个类，均已包含在这 46 个条目内。

- 赌博筹码 `GamblingChip` 单独处理。[Driver.readyChip](../src/main/java/sts1solver/drive/Driver.java) 要求当前动作恰为原版开场选牌，尚未选牌，可以选零张，后续只允许外观等待动作。
- 奥利哈钢 `Orichalcum` 在结束回合时若没有格挡就获得 6 点格挡。导入要求只有一件且 `trigger=false`，强制走普通战斗的手牌顺序规划路径。

<details>
<summary>查看 46 个可直接携带的已注册遗物</summary>

**按原版 ID 识别（16）**

- `Burning Blood`、`Ring of the Snake`、`Cracked Core`、`PureWater`、`Bag of Preparation`、`Anchor`、`Lantern`、`Vajra`
- `Oddly Smooth Stone`、`DataDisk`、`Bag of Marbles`、`PreservedInsect`、`Red Mask`、`Girya`、`Strawberry`、`Empty Cage`

**按原版类识别（30）**

- `BustedCrown`、`CoffeeDripper`、`Courier`、`DreamCatcher`、`Ectoplasm`、`EternalFeather`、`FrozenEye`、`FusionHammer`
- `GoldenIdol`、`JuzuBracelet`、`Mango`、`Matryoshka`、`MawBank`、`MealTicket`、`MembershipCard`、`NeowsLament`
- `NlothsGift`、`NlothsMask`、`OldCoin`、`Pear`、`PotionBelt`、`PrayerWheel`、`QuestionCard`、`RegalPillow`
- `Shovel`、`SmilingMask`、`SpiritPoop`、`TinyChest`、`WhiteBeast`、`WingBoots`

</details>

<details>
<summary>查看未放行的 130 个已注册遗物类</summary>

- `Abacus`、`Akabeko`、`AncientTeaSet`、`ArtOfWar`、`Astrolabe`、`BirdFacedUrn`、`BlackStar`
- `BloodVial`、`BloodyIdol`、`BlueCandle`、`Boot`、`BottledFlame`、`BottledLightning`、`BottledTornado`
- `BronzeScales`、`Calipers`、`CallingBell`、`CaptainsWheel`、`Cauldron`、`CentennialPuzzle`、`CeramicFish`
- `ChemicalX`、`ClockworkSouvenir`、`CultistMask`、`CursedKey`、`DarkstonePeriapt`、`DeadBranch`、`DollysMirror`
- `DuVuDoll`、`Enchiridion`、`FaceOfCleric`、`FossilizedHelix`、`FrozenEgg2`、`Ginger`、`GremlinHorn`
- `GremlinMask`、`HandDrill`、`HappyFlower`、`HornCleat`、`IceCream`、`IncenseBurner`、`InkBottle`
- `Kunai`、`LetterOpener`、`LizardTail`、`MarkOfTheBloom`、`MeatOnTheBone`、`MedicalKit`、`MercuryHourglass`
- `MoltenEgg2`、`MummifiedHand`、`MutagenicStrength`、`Necronomicon`、`NilrysCodex`、`Nunchaku`、`OddMushroom`
- `Omamori`、`OrangePellets`、`OrnamentalFan`、`Orrery`、`PandorasBox`、`Pantograph`、`PeacePipe`
- `PenNib`、`PhilosopherStone`、`Pocketwatch`、`PrismaticShard`、`RunicDome`、`RunicPyramid`、`SacredBark`
- `Shuriken`、`SingingBowl`、`SlaversCollar`、`Sling`、`SneckoEye`、`Sozu`、`SsserpentHead`
- `StoneCalendar`、`StrangeSpoon`、`StrikeDummy`、`Sundial`、`ThreadAndNeedle`、`TinyHouse`、`Toolbox`
- `Torii`、`ToxicEgg2`、`ToyOrnithopter`、`TungstenRod`、`Turnip`、`UnceasingTop`、`VelvetChoker`
- `Waffle`、`WarPaint`、`WarpedTongs`、`Whetstone`、`HoveringKite`、`NinjaScroll`、`PaperCrane`
- `RingOfTheSerpent`、`SneckoSkull`、`TheSpecimen`、`Tingsha`、`ToughBandages`、`TwistedFunnel`、`WristBlade`
- `BlackBlood`、`Brimstone`、`ChampionsBelt`、`CharonsAshes`、`MagicFlower`、`MarkOfPain`、`PaperFrog`
- `RedSkull`、`RunicCube`、`SelfFormingClay`、`EmotionChip`、`FrozenCore`、`GoldPlatedCables`、`Inserter`
- `NuclearBattery`、`RunicCapacitor`、`SymbioticVirus`、`CloakClasp`、`Damaru`、`GoldenEye`、`HolyWater`
- `Melange`、`VioletLotus`、`TeardropLocket`、`Duality`

</details>

## 药水

以 `PotionHelper.getPotion(String)` 实际构造的 42 个不同类计数。[BeltSnapshot](../src/main/java/sts1solver/search/BeltSnapshot.java) 与 [NumericBelt](../src/main/java/sts1solver/fast/NumericBelt.java) 有 13 种主动效果。普通战斗按物理槽位导入，上限 9 槽，并区分强制、智能和禁用策略。分裂战最多启用一瓶火焰药水。收尾只允许空槽或火焰药水，且拒绝强制用药。

| 能力 | 数量 | 具体类 |
|---|---:|---|
| 主动，指定目标 | 4 | `FirePotion`、`FearPotion`、`PoisonPotion`、`WeakenPotion` |
| 主动，无指定目标 | 9 | `StrengthPotion`、`DexterityPotion`、`BlockPotion`、`EnergyPotion`、`ExplosivePotion`、`FocusPotion`、`SwiftPotion`、`SpeedPotion`、`SteroidPotion` |
| 只能有条件跳过 | 5 | `PotionOfCapacity`、`AncientPotion`、`LiquidBronze`、`EssenceOfSteel`、`CultistPotion` |
| 其余缺主动或自动效果 | 24 | 见下方清单 |

[PassiveInventory.MANUAL](../src/main/java/sts1solver/search/PassiveInventory.java) 的 17 个手动药水类中有 12 个已经支持主动效果，火焰药水另行计入。余下 5 个可以按策略禁用。若为智能模式，只能在满足单敌等附加条件时尝试无伤、零药水的胜局。瓶中精灵等自动触发药水不能按空槽处理。

<details>
<summary>查看其余 24 个药水类</summary>

- `Ambrosia`、`BottledMiracle`、`EssenceOfDarkness`、`SkillPotion`、`PowerPotion`、`AttackPotion`
- `ColorlessPotion`、`BlessingOfTheForge`、`CunningPotion`、`DistilledChaosPotion`、`RegenPotion`、`GhostInAJar`
- `LiquidMemories`、`GamblersBrew`、`BloodPotion`、`StancePotion`、`DuplicationPotion`、`Elixir`
- `FruitJuice`、`SneckoOil`、`FairyPotion`、`SmokeBomb`、`EntropicBrew`、`HeartOfIron`

</details>

## 敌人

以游戏 `monsters` 包下直接继承 `AbstractMonster` 的 66 个公开具体类为分母，包含事件对象与召唤物。[EnemySnapshot](../src/main/java/sts1solver/search/EnemySnapshot.java) 有 20 类普通预测，[SlimeSnapshot](../src/main/java/sts1solver/search/SlimeSnapshot.java) 有 5 类分裂识别。两种中型史莱姆重复，合并后有 23 类多回合预测，仍缺 43 类。收尾接纳 15 类，其中 14 类重复，独有的红色奴隶贩子 `SlaverRed` 只能在当回合结束战斗。

| 规则路径 | 类数 | 具体类 |
|---|---:|---|
| 普通，仅限单敌 | 9 | `JawWorm`、`SlaverBlue`、`GremlinNob`、`Lagavulin`、`GremlinWizard`、`GremlinTsundere`、`BanditBear`、`BanditLeader`、`TorchHead` |
| 普通，单敌或同类组 | 2 | `Cultist`、`Sentry` |
| 普通，支持受限混编 | 9 | `FungiBeast`、`GremlinFat`、`GremlinThief`、`LouseNormal`、`LouseDefensive`、`AcidSlime_S`、`SpikeSlime_S`、`AcidSlime_M`、`SpikeSlime_M` |
| 分裂阶段 | 5 | `SlimeBoss`、`SpikeSlime_L`、`AcidSlime_L`、`SpikeSlime_M`、`AcidSlime_M` |
| 收尾白名单 | 15 | `JawWorm`、`Cultist`、`SlaverBlue`、`SlaverRed`、`GremlinNob`、`AcidSlime_S`、`AcidSlime_M`、`SpikeSlime_S`、`SpikeSlime_M`、`LouseNormal`、`LouseDefensive`、`GremlinThief`、`GremlinFat`、`GremlinWizard`、`GremlinTsundere` |

普通入口最多 3 个房间槽位。[EnemyTurns](../src/main/java/sts1solver/fast/EnemyTurns.java) 与 [EnemyBranches](../src/main/java/sts1solver/fast/EnemyBranches.java) 对意图历史、睡眠、孢子云、蜷缩、仪式和敌人死亡时点分别校验。分裂路径最多同时表示 4 个存活目标。收尾最多 5 个目标，敌方能力只接受蜷缩。熊、罗密欧和火炬头只支持单敌，整组强盗和收藏家战斗仍未覆盖。

### 所有入口仍缺的 42 个敌人类

**exordium（5）**

- `ApologySlime`、`GremlinWarrior`、`Hexaghost`、`Looter`、`TheGuardian`

**city（17）**

- `BanditPointy`、`BookOfStabbing`、`BronzeAutomaton`、`BronzeOrb`、`Byrd`、`Centurion`、`Champ`
- `Chosen`、`GremlinLeader`、`Healer`、`Mugger`、`ShelledParasite`、`SnakePlant`、`Snecko`
- `SphericGuardian`、`Taskmaster`、`TheCollector`

**beyond（17）**

- `AwakenedOne`、`Darkling`、`Deca`、`Donu`、`Exploder`、`GiantHead`、`Maw`
- `Nemesis`、`OrbWalker`、`Reptomancer`、`Repulsor`、`SnakeDagger`、`Spiker`、`SpireGrowth`
- `TimeEater`、`Transient`、`WrithingMass`

**ending（3）**

- `CorruptHeart`、`SpireShield`、`SpireSpear`

## 适用范围

以上分母限于本页列明的原版注册条目或具体类。[ContinuationBound](../src/main/java/sts1solver/search/ContinuationBound.java) 的名单还用于检查动作和风险，单独出现在该类中不表示已实现效果。第三方战斗 Mod、未识别的物品或状态、未覆盖的组合都可能使导入失败。预览入口对未覆盖局面返回不支持。只有锁定的候选胜局可以提交隔离镜像复核，复核失败不能执行该路线。
