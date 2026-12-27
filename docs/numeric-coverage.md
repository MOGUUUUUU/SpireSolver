# 纯数值求解评审附录 · 原版入口清单

> 这里保留迁移前的注册清单和中文名。查当前版本请看[原版差分与搜索实测](benchmarks/vanilla.md)。

[返回架构评审](numeric-search-review.md) · [卡牌](#卡牌) · [遗物](#遗物) · [药水](#药水) · [敌人](#敌人)

2026-12-27 只读核查。以本机一代 `desktop-1.0.jar`（SHA-256 前八位 `CFAD868A`）为准。中文名取自该文件内的 `localization/zhs`，以游戏 ID 或实际类区分同名对象。可用页面查找定位单项。

**本表只记录入口和静态分类。** 有映射的条目仍可能受牌面、进阶、其他物品、敌人和状态限制。未映射指当前紧凑规划器的缺口，现有混合求解器有时能经其他路径处理。每项的完整规则、原生逐步差分、组合和实战覆盖都要另行取证。本轮没有运行新测试。

## 卡牌

从 `CardLibrary.initialize` 调用的六个无参注册方法提取 370 个唯一 ID，匹配 [NativeTactics.kind](../src/main/java/sts1solver/search/NativeTactics.java) 和 [PhaseKernel.supports](../src/main/java/sts1solver/fast/PhaseKernel.java)。升级版与原版共用 ID。职业打击、防御各有独立 ID。效果名是代码分支，多个 ID 可以共用分支，不能据此认定效果完全相同。

普通入口映射 86 个 ID，余 284 个。分裂入口允许其中 56 个。表中“可进入”仅表示牌种通过分裂白名单。普通入口的 `INERT` 和 `ETHEREAL` 共 6 个 ID 只跟踪牌序或离场，现有 [playable](../src/main/java/sts1solver/fast/CombatKernel.java) 不允许主动打出。更改诅咒或状态牌可打出条件的遗物仍须另建规则。

| 注册分组 | ID 数 | 普通映射 | 分裂白名单 | 普通未映射 |
|---|---:|---:|---:|---:|
| 铁甲战士 | 75 | 21 | 19 | 54 |
| 静默猎手 | 75 | 24 | 14 | 51 |
| 故障机器人 | 75 | 16 | 7 | 59 |
| 观者 | 75 | 11 | 4 | 64 |
| 常规无色 | 35 | 5 | 5 | 30 |
| 特殊无色 | 4 | 0 | 0 | 4 |
| 临时牌 | 9 | 2 | 0 | 7 |
| 状态牌 | 5 | 3 | 3 | 2 |
| 许愿选项 | 3 | 0 | 0 | 3 |
| 诅咒 | 14 | 4 | 4 | 10 |
| 合计 | 370 | 86 | 56 | 284 |

注册表外另查运行时构造对象。例如 `StancePotion.use` 直接创建 `ChooseCalm` 与 `ChooseWrath`，两项都要在选择流程验收。直接扫描职业包还会捞到未注册的 `Impulse`、`Discipline`、`Unraveling`。应按实际可达性定范围，不能仅靠类名增减分母。

### 铁甲战士

| 中文名 | 原版 ID | 普通入口 | 分裂入口 |
|---|---|---|---|
| 愤怒 | `Anger` | `ANGER` | 可进入 |
| 武装 | `Armaments` | 未映射 | — |
| 壁垒 | `Barricade` | 未映射 | — |
| 痛击 | `Bash` | `BASH` | 可进入 |
| 战斗专注 | `Battle Trance` | 未映射 | — |
| 狂暴 | `Berserk` | 未映射 | — |
| 以血还血 | `Blood for Blood` | 未映射 | — |
| 放血 | `Bloodletting` | 未映射 | — |
| 重锤 | `Bludgeon` | `STRIKE` | 可进入 |
| 全身撞击 | `Body Slam` | `SLAM` | 可进入 |
| 残暴 | `Brutality` | 未映射 | — |
| 燃烧契约 | `Burning Pact` | 未映射 | — |
| 残杀 | `Carnage` | 未映射 | — |
| 交锋 | `Clash` | 未映射 | — |
| 顺劈斩 | `Cleave` | `CLEAVE` | 可进入 |
| 金刚臂 | `Clothesline` | `NEUTRALIZE` | 可进入 |
| 自燃 | `Combust` | 未映射 | — |
| 腐化 | `Corruption` | 未映射 | — |
| 黑暗之拥 | `Dark Embrace` | 未映射 | — |
| 防御 | `Defend_R` | `DEFEND` | 可进入 |
| 恶魔形态 | `Demon Form` | 未映射 | — |
| 缴械 | `Disarm` | 未映射 | — |
| 双发 | `Double Tap` | 未映射 | — |
| 飞身踢 | `Dropkick` | 未映射 | — |
| 双持 | `Dual Wield` | 未映射 | — |
| 巩固 | `Entrench` | 未映射 | — |
| 进化 | `Evolve` | 未映射 | — |
| 发掘 | `Exhume` | 未映射 | — |
| 狂宴 | `Feed` | 未映射 | — |
| 无惧疼痛 | `Feel No Pain` | 未映射 | — |
| 恶魔之焰 | `Fiend Fire` | 未映射 | — |
| 火焰吐息 | `Fire Breathing` | 未映射 | — |
| 火焰屏障 | `Flame Barrier` | 未映射 | — |
| 活动肌肉 | `Flex` | 未映射 | — |
| 幽灵铠甲 | `Ghostly Armor` | 未映射 | — |
| 破灭 | `Havoc` | 未映射 | — |
| 头槌 | `Headbutt` | 未映射 | — |
| 重刃 | `Heavy Blade` | 未映射 | — |
| 御血术 | `Hemokinesis` | 未映射 | — |
| 燔祭 | `Immolate` | 未映射 | — |
| 岿然不动 | `Impervious` | `EXHAUST` | 可进入 |
| 地狱之刃 | `Infernal Blade` | 未映射 | — |
| 燃烧 | `Inflame` | `INFLAME` | 可进入 |
| 威吓 | `Intimidate` | `INTIMIDATE` | — |
| 铁斩波 | `Iron Wave` | `WAVE` | 可进入 |
| 势不可当 | `Juggernaut` | 未映射 | — |
| 突破极限 | `Limit Break` | 未映射 | — |
| 金属化 | `Metallicize` | 未映射 | — |
| 祭品 | `Offering` | 未映射 | — |
| 完美打击 | `Perfected Strike` | 未映射 | — |
| 剑柄打击 | `Pommel Strike` | `POMMEL` | 可进入 |
| 硬撑 | `Power Through` | 未映射 | — |
| 连续拳 | `Pummel` | `PUMMEL` | 可进入 |
| 狂怒 | `Rage` | 未映射 | — |
| 暴走 | `Rampage` | 未映射 | — |
| 死亡收割 | `Reaper` | 未映射 | — |
| 无谋冲锋 | `Reckless Charge` | 未映射 | — |
| 撕裂 | `Rupture` | 未映射 | — |
| 灼热攻击 | `Searing Blow` | 未映射 | — |
| 重振精神 | `Second Wind` | 未映射 | — |
| 盛怒 | `Seeing Red` | `ENERGY` | 可进入 |
| 哨卫 | `Sentinel` | 未映射 | — |
| 断魂斩 | `Sever Soul` | 未映射 | — |
| 震荡波 | `Shockwave` | `SHOCKWAVE` | — |
| 耸肩无视 | `Shrug It Off` | `SHRUG` | 可进入 |
| 观察弱点 | `Spot Weakness` | 未映射 | — |
| 打击 | `Strike_R` | `STRIKE` | 可进入 |
| 飞剑回旋镖 | `Sword Boomerang` | `RANDOM_HITS` | 可进入 |
| 闪电霹雳 | `Thunderclap` | `THUNDERCLAP` | 可进入 |
| 坚毅 | `True Grit` | 未映射 | — |
| 双重打击 | `Twin Strike` | `MULTI_HIT` | 可进入 |
| 上勾拳 | `Uppercut` | `UPPERCUT` | 可进入 |
| 战吼 | `Warcry` | 未映射 | — |
| 旋风斩 | `Whirlwind` | 未映射 | — |
| 狂野打击 | `Wild Strike` | 未映射 | — |

### 静默猎手

| 中文名 | 原版 ID | 普通入口 | 分裂入口 |
|---|---|---|---|
| 精准 | `Accuracy` | 未映射 | — |
| 杂技 | `Acrobatics` | 未映射 | — |
| 肾上腺素 | `Adrenaline` | 未映射 | — |
| 余像 | `After Image` | 未映射 | — |
| 炼制药水 | `Venomology` | 未映射 | — |
| 全力攻击 | `All Out Attack` | 未映射 | — |
| 凌迟 | `A Thousand Cuts` | 未映射 | — |
| 后空翻 | `Backflip` | `POMMEL` | 可进入 |
| 背刺 | `Backstab` | `EXHAUST` | 可进入 |
| 灾祸 | `Bane` | `BANE` | — |
| 刀刃之舞 | `Blade Dance` | `BLADES` | — |
| 残影 | `Blur` | 未映射 | — |
| 弹跳药瓶 | `Bouncing Flask` | 未映射 | — |
| 子弹时间 | `Bullet Time` | 未映射 | — |
| 爆发 | `Burst` | 未映射 | — |
| 计算下注 | `Calculated Gamble` | 未映射 | — |
| 铁蒺藜 | `Caltrops` | 未映射 | — |
| 催化剂 | `Catalyst` | `CATALYST` | — |
| 勒脖 | `Choke` | 未映射 | — |
| 斗篷与匕首 | `Cloak And Dagger` | `CLOAK` | — |
| 全神贯注 | `Concentrate` | 未映射 | — |
| 尸爆术 | `Corpse Explosion` | 未映射 | — |
| 致残毒云 | `Crippling Poison` | 未映射 | — |
| 匕首雨 | `Dagger Spray` | `MULTI_HIT` | 可进入 |
| 投掷匕首 | `Dagger Throw` | `DAGGER` | — |
| 冲刺 | `Dash` | `WAVE` | 可进入 |
| 致命毒药 | `Deadly Poison` | `POISON` | — |
| 防御 | `Defend_G` | `DEFEND` | 可进入 |
| 偏折 | `Deflect` | `DEFEND` | 可进入 |
| 死吧死吧死吧 | `Die Die Die` | `EXHAUST` | 可进入 |
| 声东击西 | `Distraction` | 未映射 | — |
| 闪躲翻滚 | `Dodge and Roll` | 未映射 | — |
| 双重存在 | `Doppelganger` | 未映射 | — |
| 无尽苦痛 | `Endless Agony` | 未映射 | — |
| 涂毒 | `Envenom` | 未映射 | — |
| 逃脱计划 | `Escape Plan` | 未映射 | — |
| 内脏切除 | `Eviscerate` | 未映射 | — |
| 独门技术 | `Expertise` | 未映射 | — |
| 终结技 | `Finisher` | 未映射 | — |
| 飞镖 | `Flechettes` | 未映射 | — |
| 飞膝 | `Flying Knee` | `NEXT_ENERGY` | — |
| 灵动步法 | `Footwork` | `FOOTWORK` | — |
| 玻璃刀刃 | `Glass Knife` | 未映射 | — |
| 华丽收场 | `Grand Finale` | 未映射 | — |
| 足跟勾 | `Heel Hook` | 未映射 | — |
| 无限刀刃 | `Infinite Blades` | 未映射 | — |
| 扫腿 | `Leg Sweep` | `LEG_SWEEP` | 可进入 |
| 萎靡 | `Malaise` | 未映射 | — |
| 精巧刺击 | `Masterful Stab` | 未映射 | — |
| 中和 | `Neutralize` | `NEUTRALIZE` | 可进入 |
| 夜魇 | `Night Terror` | 未映射 | — |
| 毒雾 | `Noxious Fumes` | 未映射 | — |
| 抢占先机 | `Outmaneuver` | 未映射 | — |
| 幻影杀手 | `Phantasmal Killer` | 未映射 | — |
| 尖啸 | `PiercingWail` | 未映射 | — |
| 带毒刺击 | `Poisoned Stab` | `POISON` | — |
| 猎杀者 | `Predator` | 未映射 | — |
| 早有准备 | `Prepared` | 未映射 | — |
| 快斩 | `Quick Slash` | `POMMEL` | 可进入 |
| 本能反应 | `Reflex` | 未映射 | — |
| 千穿百刺 | `Riddle With Holes` | `MULTI_HIT` | 可进入 |
| 部署 | `Setup` | 未映射 | — |
| 串刺 | `Skewer` | 未映射 | — |
| 切割 | `Slice` | `STRIKE` | 可进入 |
| 钢铁风暴 | `Storm of Steel` | 未映射 | — |
| 打击 | `Strike_G` | `STRIKE` | 可进入 |
| 突然一拳 | `Sucker Punch` | `NEUTRALIZE` | 可进入 |
| 生存者 | `Survivor` | `SURVIVOR` | — |
| 战术大师 | `Tactician` | 未映射 | — |
| 恐怖 | `Terror` | 未映射 | — |
| 必备工具 | `Tools of the Trade` | 未映射 | — |
| 隐秘打击 | `Underhanded Strike` | 未映射 | — |
| 乾坤一掷 | `Unload` | 未映射 | — |
| 计划妥当 | `Well Laid Plans` | 未映射 | — |
| 幽魂形态 | `Wraith Form v2` | 未映射 | — |

### 故障机器人

| 中文名 | 原版 ID | 普通入口 | 分裂入口 |
|---|---|---|---|
| 汇集 | `Aggregate` | 未映射 | — |
| 万物一心 | `All For One` | 未映射 | — |
| 增幅 | `Amplify` | 未映射 | — |
| 自动护盾 | `Auto Shields` | 未映射 | — |
| 球状闪电 | `Ball Lightning` | `BALL` | — |
| 弹幕齐射 | `Barrage` | `BARRAGE` | — |
| 光束射线 | `Beam Cell` | `BASH` | 可进入 |
| 偏差认知 | `Biased Cognition` | 未映射 | — |
| 暴雪 | `Blizzard` | 未映射 | — |
| 启动流程 | `BootSequence` | 未映射 | — |
| 缓冲 | `Buffer` | 未映射 | — |
| 扩容 | `Capacitor` | 未映射 | — |
| 混沌 | `Chaos` | 未映射 | — |
| 冰寒 | `Chill` | 未映射 | — |
| 爪击 | `Gash` | 未映射 | — |
| 寒流 | `Cold Snap` | `SNAP` | — |
| 编译冲击 | `Compile Driver` | 未映射 | — |
| 充电 | `Conserve Battery` | `NEXT_ENERGY` | — |
| 耗尽 | `Consume` | 未映射 | — |
| 冷静头脑 | `Coolheaded` | `COOL` | — |
| 核心电涌 | `Core Surge` | 未映射 | — |
| 创造性AI | `Creative AI` | 未映射 | — |
| 漆黑 | `Darkness` | 未映射 | — |
| 防御 | `Defend_B` | `DEFEND` | 可进入 |
| 碎片整理 | `Defragment` | `DEFRAG` | — |
| 愁云惨淡 | `Doom and Gloom` | 未映射 | — |
| 双倍能量 | `Double Energy` | 未映射 | — |
| 双重释放 | `Dualcast` | `DUALCAST` | — |
| 回响形态 | `Echo Form` | 未映射 | — |
| 电动力学 | `Electrodynamics` | 未映射 | — |
| 裂变 | `Fission` | 未映射 | — |
| 力场 | `Force Field` | 未映射 | — |
| 超越光速 | `FTL` | 未映射 | — |
| 聚变 | `Fusion` | 未映射 | — |
| 遗传算法 | `Genetic Algorithm` | 未映射 | — |
| 冰川 | `Glacier` | `GLACIER` | — |
| 眼部攻击 | `Go for the Eyes` | 未映射 | — |
| 散热片 | `Heatsinks` | 未映射 | — |
| 你好，世界 | `Hello World` | 未映射 | — |
| 全息影像 | `Hologram` | 未映射 | — |
| 超能光束 | `Hyperbeam` | 未映射 | — |
| 飞跃 | `Leap` | `DEFEND` | 可进入 |
| 瞄准靶心 | `Lockon` | 未映射 | — |
| 循环 | `Loop` | 未映射 | — |
| 机器学习 | `Machine Learning` | 未映射 | — |
| 熔化 | `Melter` | 未映射 | — |
| 陨石打击 | `Meteor Strike` | 未映射 | — |
| 多重释放 | `Multi-Cast` | 未映射 | — |
| 超频 | `Steam Power` | 未映射 | — |
| 彩虹 | `Rainbow` | 未映射 | — |
| 重启 | `Reboot` | 未映射 | — |
| 弹回 | `Rebound` | 未映射 | — |
| 递归 | `Redo` | 未映射 | — |
| 回收 | `Recycle` | 未映射 | — |
| 硬化机体 | `Reinforced Body` | 未映射 | — |
| 重编程 | `Reprogram` | 未映射 | — |
| 狂乱撕扯 | `Rip and Tear` | `RANDOM_HITS` | 可进入 |
| 刮削 | `Scrape` | 未映射 | — |
| 搜寻 | `Seek` | 未映射 | — |
| 自我修复 | `Self Repair` | 未映射 | — |
| 快速检索 | `Skim` | `POMMEL` | 可进入 |
| 堆栈 | `Stack` | 未映射 | — |
| 静电释放 | `Static Discharge` | 未映射 | — |
| 蒸汽护壁 | `Steam` | 未映射 | — |
| 雷暴 | `Storm` | 未映射 | — |
| 精简改良 | `Streamline` | 未映射 | — |
| 打击 | `Strike_B` | `STRIKE` | 可进入 |
| 分离 | `Sunder` | 未映射 | — |
| 扫荡射线 | `Sweeping Beam` | `POMMEL` | 可进入 |
| 暴风雨 | `Tempest` | 未映射 | — |
| 雷霆打击 | `Thunder Strike` | 未映射 | — |
| 内核加速 | `Turbo` | 未映射 | — |
| 均衡 | `Undo` | 未映射 | — |
| 白噪声 | `White Noise` | 未映射 | — |
| 电击 | `Zap` | `ZAP` | — |

### 观者

| 中文名 | 原版 ID | 普通入口 | 分裂入口 |
|---|---|---|---|
| 阿尔法 | `Alpha` | 未映射 | — |
| 战歌 | `BattleHymn` | 未映射 | — |
| 渎神 | `Blasphemy` | 未映射 | — |
| 碰撞连击 | `BowlingBash` | `BOWLING_BASH` | — |
| 光辉 | `Brilliance` | 未映射 | — |
| 改造现实 | `CarveReality` | 未映射 | — |
| 收集 | `Collect` | 未映射 | — |
| 结末 | `Conclude` | 未映射 | — |
| 聚能成刃 | `ConjureBlade` | 未映射 | — |
| 供奉 | `Consecrate` | `CLEAVE` | 可进入 |
| 渐强 | `Crescendo` | 未映射 | — |
| 粉碎关节 | `CrushJoints` | 未映射 | — |
| 斩破命运 | `CutThroughFate` | 未映射 | — |
| 欺瞒现实 | `DeceiveReality` | 未映射 | — |
| 防御 | `Defend_P` | `DEFEND` | 可进入 |
| 机械降神 | `DeusExMachina` | 未映射 | — |
| 天人形态 | `DevaForm` | 未映射 | — |
| 虔信 | `Devotion` | 未映射 | — |
| 化体为空 | `EmptyBody` | `EXIT_STANCE` | — |
| 化拳为空 | `EmptyFist` | `EXIT_STANCE` | — |
| 化智为空 | `EmptyMind` | `EMPTY_MIND` | — |
| 暴怒 | `Eruption` | `ERUPTION` | — |
| 确立基础 | `Establishment` | 未映射 | — |
| 评估 | `Evaluate` | 未映射 | — |
| 斋戒 | `Fasting2` | 未映射 | — |
| 不惧妖邪 | `FearNoEvil` | 未映射 | — |
| 疾风连击 | `FlurryOfBlows` | 未映射 | — |
| 流云飞袖 | `FlyingSleeves` | 未映射 | — |
| 追击 | `FollowUp` | 未映射 | — |
| 他山之石 | `ForeignInfluence` | 未映射 | — |
| 先见之明 | `Wireheading` | 未映射 | — |
| 停顿 | `Halt` | 未映射 | — |
| 义愤填膺 | `Indignation` | 未映射 | — |
| 内心宁静 | `InnerPeace` | 未映射 | — |
| 审判 | `Judgement` | 未映射 | — |
| 幸运一击 | `JustLucky` | `SCRY` | — |
| 勤学精进 | `LessonLearned` | 未映射 | — |
| 如水 | `LikeWater` | 未映射 | — |
| 操控现实 | `MasterReality` | 未映射 | — |
| 冥想 | `Meditate` | 未映射 | — |
| 心灵堡垒 | `MentalFortress` | 未映射 | — |
| 涅槃 | `Nirvana` | 未映射 | — |
| 通晓万物 | `Omniscience` | 未映射 | — |
| 坚韧 | `Perseverance` | 未映射 | — |
| 祈祷 | `Pray` | 未映射 | — |
| 点穴 | `PathToVictory` | 未映射 | — |
| 五体投地 | `Prostrate` | 未映射 | — |
| 护身 | `Protect` | 未映射 | — |
| 诸神之黄昏 | `Ragnarok` | 未映射 | — |
| 立地升天 | `ReachHeaven` | 未映射 | — |
| 猛虎下山 | `Adaptation` | 未映射 | — |
| 圣洁 | `Sanctity` | 未映射 | — |
| 时之沙 | `SandsOfTime` | 未映射 | — |
| 腰带抽打 | `SashWhip` | 未映射 | — |
| 潦草急就 | `Scrawl` | 未映射 | — |
| 招牌技 | `SignatureMove` | 未映射 | — |
| 怒火中烧 | `Vengeance` | 未映射 | — |
| 精神护盾 | `SpiritShield` | 未映射 | — |
| 打击 | `Strike_P` | `STRIKE` | 可进入 |
| 研习 | `Study` | 未映射 | — |
| 旋身 | `Swivel` | 未映射 | — |
| 以手拒之 | `TalkToTheHand` | 未映射 | — |
| 发泄 | `Tantrum` | 未映射 | — |
| 天眼 | `ThirdEye` | 未映射 | — |
| 安宁 | `ClearTheMind` | 未映射 | — |
| 腾跃 | `Vault` | 未映射 | — |
| 警惕 | `Vigilance` | `VIGILANCE` | — |
| 当头棒喝 | `Wallop` | 未映射 | — |
| 摆手 | `WaveOfTheHand` | 未映射 | — |
| 迂回 | `Weave` | 未映射 | — |
| 回环踢 | `WheelKick` | `POMMEL` | 可进入 |
| 旋转打击 | `WindmillStrike` | 未映射 | — |
| 许愿 | `Wish` | 未映射 | — |
| 敬拜 | `Worship` | 未映射 | — |
| 火焰纹 | `WreathOfFlame` | 未映射 | — |

### 常规无色

| 中文名 | 原版 ID | 普通入口 | 分裂入口 |
|---|---|---|---|
| 神化 | `Apotheosis` | 未映射 | — |
| 包扎 | `Bandage Up` | 未映射 | — |
| 致盲 | `Blind` | 未映射 | — |
| 结茧 | `Chrysalis` | 未映射 | — |
| 黑暗镣铐 | `Dark Shackles` | 未映射 | — |
| 深呼吸 | `Deep Breath` | 未映射 | — |
| 发现 | `Discovery` | 未映射 | — |
| 闪亮登场 | `Dramatic Entrance` | `EXHAUST` | 可进入 |
| 开悟 | `Enlightenment` | 未映射 | — |
| 妙计 | `Finesse` | `SHRUG` | 可进入 |
| 亮剑 | `Flash of Steel` | `POMMEL` | 可进入 |
| 预谋 | `Forethought` | 未映射 | — |
| 优秀直觉 | `Good Instincts` | `DEFEND` | 可进入 |
| 贪婪之手 | `HandOfGreed` | 未映射 | — |
| 急躁 | `Impatience` | 未映射 | — |
| 花样百出 | `Jack Of All Trades` | 未映射 | — |
| 疯狂 | `Madness` | 未映射 | — |
| 磁力 | `Magnetism` | 未映射 | — |
| 战略大师 | `Master of Strategy` | 未映射 | — |
| 乱战 | `Mayhem` | 未映射 | — |
| 羽化 | `Metamorphosis` | 未映射 | — |
| 心灵震慑 | `Mind Blast` | 未映射 | — |
| 万能药 | `Panacea` | 未映射 | — |
| 神气制胜 | `Panache` | 未映射 | — |
| 应急按钮 | `PanicButton` | 未映射 | — |
| 净化 | `Purity` | 未映射 | — |
| 残虐天性 | `Sadistic Nature` | 未映射 | — |
| 秘密技法 | `Secret Technique` | 未映射 | — |
| 秘密武器 | `Secret Weapon` | 未映射 | — |
| 迅捷打击 | `Swift Strike` | `STRIKE` | 可进入 |
| 炸弹 | `The Bomb` | 未映射 | — |
| 深谋远虑 | `Thinking Ahead` | 未映射 | — |
| 转化 | `Transmutation` | 未映射 | — |
| 绊倒 | `Trip` | 未映射 | — |
| 暴力 | `Violence` | 未映射 | — |

### 特殊无色

| 中文名 | 原版 ID | 普通入口 | 分裂入口 |
|---|---|---|---|
| 灵体 | `Ghostly` | 未映射 | — |
| 噬咬 | `Bite` | 未映射 | — |
| J.A.X. | `J.A.X.` | 未映射 | — |
| 仪式匕首 | `RitualDagger` | 未映射 | — |

### 临时牌

| 中文名 | 原版 ID | 普通入口 | 分裂入口 |
|---|---|---|---|
| 贝塔 | `Beta` | 未映射 | — |
| 洞见 | `Insight` | 未映射 | — |
| 奇迹 | `Miracle` | `MIRACLE` | — |
| 欧米伽 | `Omega` | 未映射 | — |
| 平安 | `Safety` | 未映射 | — |
| 小刀 | `Shiv` | `SHIV` | — |
| 惩恶 | `Smite` | 未映射 | — |
| 以暴易暴 | `ThroughViolence` | 未映射 | — |
| 灭除之刃 | `Expunger` | 未映射 | — |

### 状态牌

| 中文名 | 原版 ID | 普通入口 | 分裂入口 |
|---|---|---|---|
| 灼伤 | `Burn` | 未映射 | — |
| 晕眩 | `Dazed` | `ETHEREAL` | 可进入 |
| 黏液 | `Slimed` | `SLIMED` | 可进入 |
| 虚空 | `Void` | 未映射 | — |
| 伤口 | `Wound` | `INERT` | 可进入 |

### 许愿选项

| 中文名 | 原版 ID | 普通入口 | 分裂入口 |
|---|---|---|---|
| 力大无穷 | `BecomeAlmighty` | 未映射 | — |
| 名利双收 | `FameAndFortune` | 未映射 | — |
| 永生不死 | `LiveForever` | 未映射 | — |

### 诅咒

| 中文名 | 原版 ID | 普通入口 | 分裂入口 |
|---|---|---|---|
| 进阶之灾 | `AscendersBane` | `ETHEREAL` | 可进入 |
| 铃铛的诅咒 | `CurseOfTheBell` | 未映射 | — |
| 笨拙 | `Clumsy` | `ETHEREAL` | 可进入 |
| 腐朽 | `Decay` | 未映射 | — |
| 疑虑 | `Doubt` | 未映射 | — |
| 受伤 | `Injury` | `INERT` | 可进入 |
| 死灵诅咒 | `Necronomicurse` | 未映射 | — |
| 凡庸 | `Normality` | 未映射 | — |
| 疼痛 | `Pain` | 未映射 | — |
| 寄生 | `Parasite` | 未映射 | — |
| 傲慢 | `Pride` | 未映射 | — |
| 悔恨 | `Regret` | 未映射 | — |
| 羞耻 | `Shame` | 未映射 | — |
| 苦恼 | `Writhe` | `INERT` | 可进入 |

## 遗物

按 `RelicLibrary.initialize` 统计，通用 138、红 11、绿 11、蓝 9、紫 9，共 178 个。已注册的 16 个经 [passiveRelic](../src/main/java/sts1solver/search/NativeTactics.java) 按 ID 识别，另 30 个经 [OUTSIDE](../src/main/java/sts1solver/search/PassiveInventory.java) 按确切类识别。余 132 个未放行。OUTSIDE 中另有未注册的 `Circlet` 和 `RedCirclet`，须另查其可达渠道。准入还受 [ContinuationBound](../src/main/java/sts1solver/search/ContinuationBound.java) 限制。

“按 ID”和“按类”都只说明允许读入。开场已结算、跨回合持续触发、仅战后发生、确实对战中无影响这四种语义要分别审查。

| 中文名 | 原版 ID | 类名 | 数值入口 |
|---|---|---|---|
| 算盘 | `TheAbacus` | `Abacus` | 未放行 |
| 赤牛 | `Akabeko` | `Akabeko` | 未放行 |
| 锚 | `Anchor` | `Anchor` | 按 ID |
| 古茶具套装 | `Ancient Tea Set` | `AncientTeaSet` | 未放行 |
| 孙子兵法 | `Art of War` | `ArtOfWar` | 未放行 |
| 星盘 | `Astrolabe` | `Astrolabe` | 未放行 |
| 弹珠袋 | `Bag of Marbles` | `BagOfMarbles` | 按 ID |
| 准备背包 | `Bag of Preparation` | `BagOfPreparation` | 按 ID |
| 鸟面瓮 | `Bird Faced Urn` | `BirdFacedUrn` | 未放行 |
| 黑星 | `Black Star` | `BlackStar` | 未放行 |
| 小血瓶 | `Blood Vial` | `BloodVial` | 未放行 |
| 鲜血神像 | `Bloody Idol` | `BloodyIdol` | 未放行 |
| 蓝蜡烛 | `Blue Candle` | `BlueCandle` | 未放行 |
| 发条靴 | `Boot` | `Boot` | 未放行 |
| 瓶装火焰 | `Bottled Flame` | `BottledFlame` | 未放行 |
| 瓶装闪电 | `Bottled Lightning` | `BottledLightning` | 未放行 |
| 瓶装旋风 | `Bottled Tornado` | `BottledTornado` | 未放行 |
| 铜制鳞片 | `Bronze Scales` | `BronzeScales` | 未放行 |
| 破碎金冠 | `Busted Crown` | `BustedCrown` | 按类 |
| 外卡钳 | `Calipers` | `Calipers` | 未放行 |
| 召唤铃铛 | `Calling Bell` | `CallingBell` | 未放行 |
| 舵盘 | `CaptainsWheel` | `CaptainsWheel` | 未放行 |
| 大锅 | `Cauldron` | `Cauldron` | 未放行 |
| 百年积木 | `Centennial Puzzle` | `CentennialPuzzle` | 未放行 |
| 陶瓷小鱼 | `CeramicFish` | `CeramicFish` | 未放行 |
| 化学物X | `Chemical X` | `ChemicalX` | 未放行 |
| 齿轮工艺品 | `ClockworkSouvenir` | `ClockworkSouvenir` | 未放行 |
| 咖啡滤杯 | `Coffee Dripper` | `CoffeeDripper` | 按类 |
| 送货员 | `The Courier` | `Courier` | 按类 |
| 邪教徒头套 | `CultistMask` | `CultistMask` | 未放行 |
| 诅咒钥匙 | `Cursed Key` | `CursedKey` | 未放行 |
| 黑石护符 | `Darkstone Periapt` | `DarkstonePeriapt` | 未放行 |
| 枯木树枝 | `Dead Branch` | `DeadBranch` | 未放行 |
| 多利之镜 | `DollysMirror` | `DollysMirror` | 未放行 |
| 捕梦网 | `Dream Catcher` | `DreamCatcher` | 按类 |
| 毒巫娃娃 | `Du-Vu Doll` | `DuVuDoll` | 未放行 |
| 灵体外质 | `Ectoplasm` | `Ectoplasm` | 按类 |
| 空鸟笼 | `Empty Cage` | `EmptyCage` | 按 ID |
| 英雄宝典 | `Enchiridion` | `Enchiridion` | 未放行 |
| 永恒羽毛 | `Eternal Feather` | `EternalFeather` | 按类 |
| 牧师的脸 | `FaceOfCleric` | `FaceOfCleric` | 未放行 |
| 螺类化石 | `FossilizedHelix` | `FossilizedHelix` | 未放行 |
| 冻结之蛋 | `Frozen Egg 2` | `FrozenEgg2` | 未放行 |
| 冻结之眼 | `Frozen Eye` | `FrozenEye` | 按类 |
| 融合之锤 | `Fusion Hammer` | `FusionHammer` | 按类 |
| 赌博筹码 | `Gambling Chip` | `GamblingChip` | 未放行 |
| 生姜 | `Ginger` | `Ginger` | 未放行 |
| 壶铃 | `Girya` | `Girya` | 按 ID |
| 金神像 | `Golden Idol` | `GoldenIdol` | 按类 |
| 地精之角 | `Gremlin Horn` | `GremlinHorn` | 未放行 |
| 地精容貌 | `GremlinMask` | `GremlinMask` | 未放行 |
| 手钻 | `HandDrill` | `HandDrill` | 未放行 |
| 开心小花 | `Happy Flower` | `HappyFlower` | 未放行 |
| 船夹板 | `HornCleat` | `HornCleat` | 未放行 |
| 冰淇淋 | `Ice Cream` | `IceCream` | 未放行 |
| 香炉 | `Incense Burner` | `IncenseBurner` | 未放行 |
| 墨水瓶 | `InkBottle` | `InkBottle` | 未放行 |
| 佛珠手链 | `Juzu Bracelet` | `JuzuBracelet` | 按类 |
| 苦无 | `Kunai` | `Kunai` | 未放行 |
| 灯笼 | `Lantern` | `Lantern` | 按 ID |
| 开信刀 | `Letter Opener` | `LetterOpener` | 未放行 |
| 蜥蜴尾巴 | `Lizard Tail` | `LizardTail` | 未放行 |
| 芒果 | `Mango` | `Mango` | 按类 |
| 绽放印记 | `Mark of the Bloom` | `MarkOfTheBloom` | 未放行 |
| 套娃 | `Matryoshka` | `Matryoshka` | 按类 |
| 巨口储蓄罐 | `MawBank` | `MawBank` | 按类 |
| 餐券 | `MealTicket` | `MealTicket` | 按类 |
| 带骨肉 | `Meat on the Bone` | `MeatOnTheBone` | 未放行 |
| 医药箱 | `Medical Kit` | `MedicalKit` | 未放行 |
| 会员卡 | `Membership Card` | `MembershipCard` | 按类 |
| 水银沙漏 | `Mercury Hourglass` | `MercuryHourglass` | 未放行 |
| 熔火之蛋 | `Molten Egg 2` | `MoltenEgg2` | 未放行 |
| 干瘪之手 | `Mummified Hand` | `MummifiedHand` | 未放行 |
| 突变之力 | `MutagenicStrength` | `MutagenicStrength` | 未放行 |
| 死灵之书 | `Necronomicon` | `Necronomicon` | 未放行 |
| 涅奥的悲恸 | `NeowsBlessing` | `NeowsLament` | 按类 |
| 尼利的宝典 | `Nilry's Codex` | `NilrysCodex` | 未放行 |
| 恩洛斯的礼物 | `Nloth's Gift` | `NlothsGift` | 按类 |
| 恩洛斯的饥饿的脸 | `NlothsMask` | `NlothsMask` | 按类 |
| 双节棍 | `Nunchaku` | `Nunchaku` | 未放行 |
| 意外光滑的石头 | `Oddly Smooth Stone` | `OddlySmoothStone` | 按 ID |
| 奇怪蘑菇 | `Odd Mushroom` | `OddMushroom` | 未放行 |
| 古钱币 | `Old Coin` | `OldCoin` | 按类 |
| 御守 | `Omamori` | `Omamori` | 未放行 |
| 橙色药丸 | `OrangePellets` | `OrangePellets` | 未放行 |
| 奥利哈钢 | `Orichalcum` | `Orichalcum` | 未放行 |
| 精致折扇 | `Ornamental Fan` | `OrnamentalFan` | 未放行 |
| 星系仪 | `Orrery` | `Orrery` | 未放行 |
| 潘多拉的魔盒 | `Pandora's Box` | `PandorasBox` | 未放行 |
| 缩放仪 | `Pantograph` | `Pantograph` | 未放行 |
| 宁静烟斗 | `Peace Pipe` | `PeacePipe` | 未放行 |
| 梨子 | `Pear` | `Pear` | 按类 |
| 钢笔尖 | `Pen Nib` | `PenNib` | 未放行 |
| 贤者之石 | `Philosopher's Stone` | `PhilosopherStone` | 未放行 |
| 怀表 | `Pocketwatch` | `Pocketwatch` | 未放行 |
| 药水腰带 | `Potion Belt` | `PotionBelt` | 按类 |
| 转经轮 | `Prayer Wheel` | `PrayerWheel` | 按类 |
| 昆虫标本 | `PreservedInsect` | `PreservedInsect` | 按 ID |
| 棱镜碎片 | `PrismaticShard` | `PrismaticShard` | 未放行 |
| 问号牌 | `Question Card` | `QuestionCard` | 按类 |
| 红面具 | `Red Mask` | `RedMask` | 按 ID |
| 皇家枕头 | `Regal Pillow` | `RegalPillow` | 按类 |
| 符文圆顶 | `Runic Dome` | `RunicDome` | 未放行 |
| 符文金字塔 | `Runic Pyramid` | `RunicPyramid` | 未放行 |
| 神圣树皮 | `SacredBark` | `SacredBark` | 未放行 |
| 铲子 | `Shovel` | `Shovel` | 按类 |
| 手里剑 | `Shuriken` | `Shuriken` | 未放行 |
| 颂钵 | `Singing Bowl` | `SingingBowl` | 未放行 |
| 奴隶贩子颈环 | `SlaversCollar` | `SlaversCollar` | 未放行 |
| 勇气投石索 | `Sling` | `Sling` | 未放行 |
| 微笑面具 | `Smiling Mask` | `SmilingMask` | 按类 |
| 异蛇之眼 | `Snecko Eye` | `SneckoEye` | 未放行 |
| 添水 | `Sozu` | `Sozu` | 未放行 |
| 精灵便便 | `Spirit Poop` | `SpiritPoop` | 按类 |
| 蛇的头 | `SsserpentHead` | `SsserpentHead` | 未放行 |
| 历石 | `StoneCalendar` | `StoneCalendar` | 未放行 |
| 奇怪的勺子 | `Strange Spoon` | `StrangeSpoon` | 未放行 |
| 草莓 | `Strawberry` | `Strawberry` | 按 ID |
| 打击木偶 | `StrikeDummy` | `StrikeDummy` | 未放行 |
| 日晷 | `Sundial` | `Sundial` | 未放行 |
| 针线 | `Thread and Needle` | `ThreadAndNeedle` | 未放行 |
| 小宝箱 | `Tiny Chest` | `TinyChest` | 按类 |
| 小屋子 | `Tiny House` | `TinyHouse` | 未放行 |
| 工具箱 | `Toolbox` | `Toolbox` | 未放行 |
| 鸟居 | `Torii` | `Torii` | 未放行 |
| 毒素之蛋 | `Toxic Egg 2` | `ToxicEgg2` | 未放行 |
| 玩具扑翼飞机 | `Toy Ornithopter` | `ToyOrnithopter` | 未放行 |
| 钨合金棍 | `TungstenRod` | `TungstenRod` | 未放行 |
| 萝卜 | `Turnip` | `Turnip` | 未放行 |
| 不休陀螺 | `Unceasing Top` | `UnceasingTop` | 未放行 |
| 金刚杵 | `Vajra` | `Vajra` | 按 ID |
| 天鹅绒颈圈 | `Velvet Choker` | `VelvetChoker` | 未放行 |
| 李家华夫饼 | `Lee's Waffle` | `Waffle` | 未放行 |
| 战纹涂料 | `War Paint` | `WarPaint` | 未放行 |
| 弯曲铁钳 | `WarpedTongs` | `WarpedTongs` | 未放行 |
| 磨刀石 | `Whetstone` | `Whetstone` | 未放行 |
| 白兽雕像 | `White Beast Statue` | `WhiteBeast` | 按类 |
| 羽翼之靴 | `WingedGreaves` | `WingBoots` | 按类 |
| 悬浮风筝 | `HoveringKite` | `HoveringKite` | 未放行 |
| 忍术卷轴 | `Ninja Scroll` | `NinjaScroll` | 未放行 |
| 纸鹤 | `Paper Crane` | `PaperCrane` | 未放行 |
| 长蛇戒指 | `Ring of the Serpent` | `RingOfTheSerpent` | 未放行 |
| 蛇之戒指 | `Ring of the Snake` | `SnakeRing` | 按 ID |
| 异蛇头骨 | `Snake Skull` | `SneckoSkull` | 未放行 |
| 生物样本 | `The Specimen` | `TheSpecimen` | 未放行 |
| 铜钹 | `Tingsha` | `Tingsha` | 未放行 |
| 结实绷带 | `Tough Bandages` | `ToughBandages` | 未放行 |
| 扭曲漏斗 | `TwistedFunnel` | `TwistedFunnel` | 未放行 |
| 袖剑 | `WristBlade` | `WristBlade` | 未放行 |
| 黑暗之血 | `Black Blood` | `BlackBlood` | 未放行 |
| 硫磺 | `Brimstone` | `Brimstone` | 未放行 |
| 燃烧之血 | `Burning Blood` | `BurningBlood` | 按 ID |
| 冠军腰带 | `Champion Belt` | `ChampionsBelt` | 未放行 |
| 卡戎之灰 | `Charon's Ashes` | `CharonsAshes` | 未放行 |
| 魔法花 | `Magic Flower` | `MagicFlower` | 未放行 |
| 痛楚印记 | `Mark of Pain` | `MarkOfPain` | 未放行 |
| 纸蛙 | `Paper Frog` | `PaperFrog` | 未放行 |
| 红头骨 | `Red Skull` | `RedSkull` | 未放行 |
| 符文立方体 | `Runic Cube` | `RunicCube` | 未放行 |
| 自成型黏土 | `Self Forming Clay` | `SelfFormingClay` | 未放行 |
| 破损核心 | `Cracked Core` | `CrackedCore` | 按 ID |
| 数据磁盘 | `DataDisk` | `DataDisk` | 按 ID |
| 情感芯片 | `Emotion Chip` | `EmotionChip` | 未放行 |
| 冻结核心 | `FrozenCore` | `FrozenCore` | 未放行 |
| 镀金缆线 | `Cables` | `GoldPlatedCables` | 未放行 |
| 机械臂 | `Inserter` | `Inserter` | 未放行 |
| 核能电池 | `Nuclear Battery` | `NuclearBattery` | 未放行 |
| 符文电容器 | `Runic Capacitor` | `RunicCapacitor` | 未放行 |
| 共生病毒 | `Symbiotic Virus` | `SymbioticVirus` | 未放行 |
| 斗篷扣 | `CloakClasp` | `CloakClasp` | 未放行 |
| 手摇鼓 | `Damaru` | `Damaru` | 未放行 |
| 黄金眼 | `GoldenEye` | `GoldenEye` | 未放行 |
| 圣水 | `HolyWater` | `HolyWater` | 未放行 |
| 美琅脂 | `Melange` | `Melange` | 未放行 |
| 至纯之水 | `PureWater` | `PureWater` | 按 ID |
| 紫色莲花 | `VioletLotus` | `VioletLotus` | 未放行 |
| 泪滴吊坠盒 | `TeardropLocket` | `TeardropLocket` | 未放行 |
| 两仪 | `Yang` | `Duality` | 未放行 |

## 药水

按 `PotionHelper.getPotion(String)` 中实际构造的 42 个不同药水类去重，不重复计算默认分支的火焰药水。此口径不表示所有职业都能遇到每种药水。现有多回合数值入口只为 3 种药水提供受限主动使用路径。格挡与力量药水同时也在 17 种手动药水名单中。下表的“仅可跳过”只表示受限局面可以按策略禁用，或尝试不用药的无损胜局，不代表已模拟喝下效果。不能把自动触发的药水当成空槽。

| 中文名 | 原版 ID | 类名 | 当前多回合数值处理 |
|---|---|---|---|
| 仙馔密酒 | `Ambrosia` | `Ambrosia` | 缺主动或自动效果 |
| 瓶装奇迹 | `BottledMiracle` | `BottledMiracle` | 缺主动或自动效果 |
| 暗之精华 | `EssenceOfDarkness` | `EssenceOfDarkness` | 缺主动或自动效果 |
| 格挡药水 | `Block Potion` | `BlockPotion` | 特定单敌，单瓶可选 |
| 敏捷药水 | `Dexterity Potion` | `DexterityPotion` | 仅可跳过 |
| 能量药水 | `Energy Potion` | `EnergyPotion` | 仅可跳过 |
| 爆炸药水 | `Explosive Potion` | `ExplosivePotion` | 仅可跳过 |
| 火焰药水 | `Fire Potion` | `FirePotion` | 单瓶，指定目标 |
| 力量药水 | `Strength Potion` | `StrengthPotion` | 特定单敌，单瓶可选 |
| 迅捷药水 | `Swift Potion` | `SwiftPotion` | 仅可跳过 |
| 毒药水 | `Poison Potion` | `PoisonPotion` | 仅可跳过 |
| 虚弱药水 | `Weak Potion` | `WeakenPotion` | 仅可跳过 |
| 恐惧药水 | `FearPotion` | `FearPotion` | 仅可跳过 |
| 技能药水 | `SkillPotion` | `SkillPotion` | 缺主动或自动效果 |
| 能力药水 | `PowerPotion` | `PowerPotion` | 缺主动或自动效果 |
| 攻击药水 | `AttackPotion` | `AttackPotion` | 缺主动或自动效果 |
| 无色药水 | `ColorlessPotion` | `ColorlessPotion` | 缺主动或自动效果 |
| 类固醇药水 | `SteroidPotion` | `SteroidPotion` | 仅可跳过 |
| 速度药水 | `SpeedPotion` | `SpeedPotion` | 仅可跳过 |
| 熔炉的祝福 | `BlessingOfTheForge` | `BlessingOfTheForge` | 缺主动或自动效果 |
| 扩容药水 | `PotionOfCapacity` | `PotionOfCapacity` | 仅可跳过 |
| 狡诈药水 | `CunningPotion` | `CunningPotion` | 缺主动或自动效果 |
| 精炼混沌 | `DistilledChaos` | `DistilledChaosPotion` | 缺主动或自动效果 |
| 先古药水 | `Ancient Potion` | `AncientPotion` | 仅可跳过 |
| 再生药水 | `Regen Potion` | `RegenPotion` | 缺主动或自动效果 |
| 罐装幽灵 | `GhostInAJar` | `GhostInAJar` | 缺主动或自动效果 |
| 集中药水 | `FocusPotion` | `FocusPotion` | 仅可跳过 |
| 流动铜液 | `LiquidBronze` | `LiquidBronze` | 仅可跳过 |
| 液态记忆 | `LiquidMemories` | `LiquidMemories` | 缺主动或自动效果 |
| 赌徒特酿 | `GamblersBrew` | `GamblersBrew` | 缺主动或自动效果 |
| 钢之精华 | `EssenceOfSteel` | `EssenceOfSteel` | 仅可跳过 |
| 鲜血药水 | `BloodPotion` | `BloodPotion` | 缺主动或自动效果 |
| 姿态药水 | `StancePotion` | `StancePotion` | 缺主动或自动效果 |
| 复制药水 | `DuplicationPotion` | `DuplicationPotion` | 缺主动或自动效果 |
| 万灵药水 | `ElixirPotion` | `Elixir` | 缺主动或自动效果 |
| 邪教徒药水 | `CultistPotion` | `CultistPotion` | 仅可跳过 |
| 果汁 | `Fruit Juice` | `FruitJuice` | 缺主动或自动效果 |
| 异蛇之油 | `SneckoOil` | `SneckoOil` | 缺主动或自动效果 |
| 瓶中精灵 | `FairyPotion` | `FairyPotion` | 缺主动或自动效果 |
| 烟雾弹 | `SmokeBomb` | `SmokeBomb` | 缺主动或自动效果 |
| 混沌药水 | `EntropicBrew` | `EntropicBrew` | 缺主动或自动效果 |
| 铁之心 | `HeartOfIron` | `HeartOfIron` | 缺主动或自动效果 |

## 敌人

在游戏 `monsters` 包下找到 66 个直接继承 `AbstractMonster` 的公开具体类，包括事件、召唤物与特殊占位对象。这里按类排查依赖，不能换算为房间覆盖率。[EnemySnapshot](../src/main/java/sts1solver/search/EnemySnapshot.java) 的普通映射有 15 类，[SlimeSnapshot](../src/main/java/sts1solver/search/SlimeSnapshot.java) 的分裂识别有 5 类，两个中型子体重复，合并后为 18 类。表内“普通”包括有条件的分支预测。特定意图、睡眠、死亡以及混编组合仍受额外限制。包名只表示代码位置。

| 中文名 | 原版 ID | 类名 | 包 | 数值识别 |
|---|---|---|---|---|
| 觉醒者 | `AwakenedOne` | `AwakenedOne` | beyond | 未映射 |
| 小黑 | `Darkling` | `Darkling` | beyond | 未映射 |
| 八体 | `Deca` | `Deca` | beyond | 未映射 |
| 甜圈 | `Donu` | `Donu` | beyond | 未映射 |
| 爆炸机 | `Exploder` | `Exploder` | beyond | 未映射 |
| 大脑袋 | `GiantHead` | `GiantHead` | beyond | 未映射 |
| 巨口 | `Maw` | `Maw` | beyond | 未映射 |
| 天罚 | `Nemesis` | `Nemesis` | beyond | 未映射 |
| 圆球行者 | `Orb Walker` | `OrbWalker` | beyond | 未映射 |
| 拜蛇术士 | `Reptomancer` | `Reptomancer` | beyond | 未映射 |
| 反冲机 | `Repulsor` | `Repulsor` | beyond | 未映射 |
| 匕首 | `Dagger` | `SnakeDagger` | beyond | 未映射 |
| 钉刺机 | `Spiker` | `Spiker` | beyond | 未映射 |
| 塔内增生组织 | `Serpent` | `SpireGrowth` | beyond | 未映射 |
| 时间吞噬者 | `TimeEater` | `TimeEater` | beyond | 未映射 |
| 倏忽魔 | `Transient` | `Transient` | beyond | 未映射 |
| 扭曲团块 | `WrithingMass` | `WrithingMass` | beyond | 未映射 |
| 熊 | `BanditBear` | `BanditBear` | city | 未映射 |
| 罗密欧 | `BanditLeader` | `BanditLeader` | city | 未映射 |
| 尖尖 | `BanditChild` | `BanditPointy` | city | 未映射 |
| 扎人的书 | `BookOfStabbing` | `BookOfStabbing` | city | 未映射 |
| 铜制机械人偶 | `BronzeAutomaton` | `BronzeAutomaton` | city | 未映射 |
| 铜球 | `BronzeOrb` | `BronzeOrb` | city | 未映射 |
| 异鸟 | `Byrd` | `Byrd` | city | 未映射 |
| 百夫长 | `Centurion` | `Centurion` | city | 未映射 |
| 第一勇士 | `Champ` | `Champ` | city | 未映射 |
| 被拣选者 | `Chosen` | `Chosen` | city | 未映射 |
| 地精首领 | `GremlinLeader` | `GremlinLeader` | city | 未映射 |
| 神秘术士 | `Healer` | `Healer` | city | 未映射 |
| 打劫的 | `Mugger` | `Mugger` | city | 未映射 |
| 带壳寄生怪 | `Shelled Parasite` | `ShelledParasite` | city | 未映射 |
| 蛇花 | `SnakePlant` | `SnakePlant` | city | 未映射 |
| 异蛇 | `Snecko` | `Snecko` | city | 未映射 |
| 圆球守护者 | `SphericGuardian` | `SphericGuardian` | city | 未映射 |
| 奴隶头子 | `SlaverBoss` | `Taskmaster` | city | 未映射 |
| 收藏家 | `TheCollector` | `TheCollector` | city | 未映射 |
| 火炬头 | `TorchHead` | `TorchHead` | city | 未映射 |
| 腐化之心 | `CorruptHeart` | `CorruptHeart` | ending | 未映射 |
| 高塔之盾 | `SpireShield` | `SpireShield` | ending | 未映射 |
| 高塔之矛 | `SpireSpear` | `SpireSpear` | ending | 未映射 |
| 酸液史莱姆（大） | `AcidSlime_L` | `AcidSlime_L` | exordium | 分裂 |
| 酸液史莱姆（中） | `AcidSlime_M` | `AcidSlime_M` | exordium | 普通、分裂 |
| 酸液史莱姆（小） | `AcidSlime_S` | `AcidSlime_S` | exordium | 普通 |
| 抱歉史莱姆 | `Apology Slime` | `ApologySlime` | exordium | 未映射 |
| 邪教徒 | `Cultist` | `Cultist` | exordium | 普通 |
| 真菌兽 | `FungiBeast` | `FungiBeast` | exordium | 普通 |
| 胖地精 | `GremlinFat` | `GremlinFat` | exordium | 普通 |
| 地精大块头 | `GremlinNob` | `GremlinNob` | exordium | 普通 |
| 卑鄙地精 | `GremlinThief` | `GremlinThief` | exordium | 普通 |
| 持盾地精 | `GremlinTsundere` | `GremlinTsundere` | exordium | 未映射 |
| 火大地精 | `GremlinWarrior` | `GremlinWarrior` | exordium | 未映射 |
| 地精法师 | `GremlinWizard` | `GremlinWizard` | exordium | 未映射 |
| 六火亡魂 | `Hexaghost` | `Hexaghost` | exordium | 未映射 |
| 大颚虫 | `JawWorm` | `JawWorm` | exordium | 普通 |
| 乐加维林 | `Lagavulin` | `Lagavulin` | exordium | 普通 |
| 抢劫的 | `Looter` | `Looter` | exordium | 未映射 |
| 虱虫 | `FuzzyLouseDefensive` | `LouseDefensive` | exordium | 普通 |
| 虱虫 | `FuzzyLouseNormal` | `LouseNormal` | exordium | 普通 |
| 哨卫 | `Sentry` | `Sentry` | exordium | 普通 |
| 奴隶贩子 | `SlaverBlue` | `SlaverBlue` | exordium | 普通 |
| 奴隶贩子 | `SlaverRed` | `SlaverRed` | exordium | 未映射 |
| 史莱姆老大 | `SlimeBoss` | `SlimeBoss` | exordium | 分裂 |
| 尖刺史莱姆（大） | `SpikeSlime_L` | `SpikeSlime_L` | exordium | 分裂 |
| 尖刺史莱姆（中） | `SpikeSlime_M` | `SpikeSlime_M` | exordium | 普通、分裂 |
| 尖刺史莱姆（小） | `SpikeSlime_S` | `SpikeSlime_S` | exordium | 普通 |
| 守护者 | `TheGuardian` | `TheGuardian` | exordium | 未映射 |
