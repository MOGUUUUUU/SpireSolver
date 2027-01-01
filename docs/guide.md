# Player guide

English | [中文](guide.zh-CN.md)

## Installation

1. Subscribe to [ModTheSpire](https://steamcommunity.com/sharedfiles/filedetails/?id=1605060445) and [BaseMod](https://steamcommunity.com/sharedfiles/filedetails/?id=1605833019).
2. Exit the game and remove old STS1-Solver.jar and duplicate SpireSolver.jar files from the game’s mods directory. Choose either the Workshop subscription or manual installation. For a manual install, copy only **SpireSolver.jar** from the archive into mods.
3. Launch with mods in Steam. Enable BaseMod and 尖塔求解 · SpireSolver. Disable other combat solvers. To start with manual play, enable 自动搜索 and turn off 自动执行.

## Read a route

**自动搜索** starts when the opening draw finishes and the board settles. Wait for a verified win before following the steps. The current action uses the card type’s color, including red for attacks and blue for skills.

- **HP 变化** measures both changes from the start of the search. The first is the change so far. The second includes predicted healing after victory. Dropping from 51 HP to 40 and healing 18 after combat gives `-11 / +7` and a projected 58 HP.
- **Turn totals** show ⚔️ damage dealt and ⚡ energy spent. A blue shield shows damage prevented when fully protected. A red cracked shield shows damage that got through, even if you healed later that turn. The 🧪 count appears when a potion is used.
- **Cards and potions** are numbered from the left. Follow the positions shown at each click, even for identical cards. Selecting and deselecting a card with *Prepared* can move it to the end of the hand and change which card a random discard hits.

Drag the title bar to move the panel or its edges to resize it. Scroll through turns and press **Home** to return to the current step.

## Choose a search mode

Open **设置 → 求解模式**. The setting persists across battles.

| Mode | Use |
|---|---|
| 自动 (Auto, default) | Uses numeric search for vanilla battles. Switches to game actions for eligible custom card packs at the start of a job. |
| 极速 (Fast) | Uses only the numeric kernel. Stops on unsupported content. |
| 兼容 (Compatibility) | Searches by running game actions in isolated copies, including on vanilla boards. All isolation checks still apply. |

Changing modes manually discards old routes and paused work. Stop execution and let pending actions settle first. If numeric replay disagrees with the game, Auto keeps any previously verified win. Without one, it checks restoration and isolation before starting Compatibility from the original position with the remaining budget. Timeouts and searches without a win do not trigger a switch. Forced Fast stops on replay mismatch.

Compatibility targets simple custom cards using standard game actions. Combat patches, combat subscribers and unisolated mutable objects can block it. It supports potion directives, pause and resume, and playback of verified wins. After the first verified win, it can spend the remaining time exploring alternatives to save HP or potions. It finishes early if it runs out of candidates. Both modes use the budgets for lost gold and new curses. Card and relic growth allowances and numeric refinement apply only to Fast.

## Automatic loop search

See the [search architecture notes in Chinese](infinite-search.zh-CN.md) for the distance estimate, verification rules and diagnostic counters.

In Fast mode, click **开始搜索** as usual. The planner looks for promising positions during the opening and on later turns. When the active deck shrinks, the hand fills or a card played this turn returns to hand, it can prioritize a short search for a repeatable sequence. It tries legal plays, including exhausting spare cards, drawing and playing powers. Exhausting cards in combat leaves the permanent deck intact.

The planner estimates how many setup decisions remain from the effects it observes in simulated play. It tracks individual copies, including cards that return to hand, draw more cards, thin the deck, refund energy or reduce costs. It can prioritize a line that discounts a reusable draw card and check it again when the card returns. The estimate only guides search. Even a promising line can run out of draws or energy.

Spending every single-use draw card early can leave too many cards outside the next hand. If a quick start fails and saving draw could close the gap, the planner can spend part of the same budget on defending, thinning the deck and drawing after a reshuffle.

The planner can discover a loop without a predefined combo. It checks physical cards, draw and discard piles, costs, stance, powers and relic counters, then tests another rotation for energy and HP loss. With Sundial it compares energy at matching counter values. A loop can deal zero damage. For example, the planner can alternate two copies of Finesse to build block and finish with Body Slam.

Setup, confirmation, repeated plays and finishers share the normal search budget. Complex shuffles or large selection trees can hide a viable loop. If an attempt stalls, the regular search can continue from its saved branches. Time Warp, the Heart’s damage cap and Beat of Death still apply. Execution requires a complete win verified by step-by-step replay in the game engine.

## Search and execution

- The general planner starts with a short beam search and switches to depth-first search within about half a second. The panel shows depth, pending branches and estimated cache use. Reaching the reward ceiling can end a search early. Turn count does not break ties.
- Before the first win, the planner explores openings that improve follow-up options. Once it finds a win, it revisits costly turns and earlier decisions. At a net loss of **3 HP or less in normal fights, 8 against elites, or 15 against bosses**, it focuses on saving more HP and potions and improving permanent rewards. This threshold counts actual post-combat healing once, excludes potion prices and lets the search continue.
- **停止搜索** pauses the search. If the general planner has a winning candidate, it tries to verify it first. Use **继续搜索** to resume from the same position. **暂未找到胜局** means the search has yet to find a win.
- The general planner makes its first verified win playable immediately. Background search continues and replaces it only after a better route passes replay. Starting playback locks the displayed route and ends refinement.
- **继续优化** keeps the verified win while looking for a better one. Use it before taking the first action.
- **执行本回合** follows the current turn, including End Turn if planned. **执行本场战斗** follows the whole route. Enable **自动搜索** before turning on automatic execution (**自动执行**).
- **停止执行** turns off automatic execution. Actions already submitted may still resolve. If you deviate from the plan, wait for animations to finish and restart with **重新搜索**.
- Open **设置** to adjust the search time limit and play interval. Choose **立即** to fast-forward card plays, selections and enemy turns during route execution. Normal speed resumes when execution ends. **0 ms** removes the extra delay between plays and keeps normal animation speed.

## Potions and growth

Open **药水** to set each bottle to **智能** (smart), **强制** (required) or **禁用** (disabled). In smart mode, use the − / + buttons next to **预期省血** to set the HP value of saving a potion from 0 to 99.

Editing a potion immediately disables the old route. A running search restarts once, about a second after the last edit. Restore the original settings within that second and the search continues from where it left off if the position is unchanged. If the solver was idle, click **开始搜索** to start or **继续搜索** to resume a paused search after restoring its settings.

Fast mode compares verified wins from the same position that still satisfy the new settings. For example, suppose using both potions prevents all damage and using only Fear Potion costs 5 HP. Distilled Chaos saves just 5 HP, below its default value of 14 HP. With equal rewards, the solver prefers the Fear Potion route of those two. A win without potions may save both.

![Potion settings](images/potions.png)

The solver accounts for healing after victory from effects such as Burning Blood, Meat on the Bone and Self Repair. When comparing wins, the solver subtracts the value of smart potions used. A potion valued at 9 HP is kept if it saves exactly 9 HP and used if it saves 10, all else equal. This value leaves the displayed HP unchanged.

Using Fairy in a Bottle, Lizard Tail or a charge of Omamori also carries a cost. Passive triggers still work when active use is disabled. They cannot satisfy a required drink.

Open **成长** and use − / + to adjust each card or relic allowance from 0 to 99 HP. Relevant encounters, cards and relics appear first in green.

![Lasting rewards](images/growth.png)

Every successful trigger adds 2 HP by default, or 3 HP for an upgraded card. Repeated triggers stack too. Two fatal hits with the same *Hand of Greed+* give a total allowance of 6 HP. With other costs equal, a base *Wish* for gold and *Genetic Algorithm+* together justify up to 5 extra HP of damage, including exactly 5. The panel still reports actual HP. Set an allowance to zero to avoid spending extra HP on that effect.

The solver counts max HP from *Feed* and *Face of Cleric*, permanent deck changes from *Lesson Learned*, *Ritual Dagger* and *Genetic Algorithm*, gold from *Hand of Greed* and *Wish*, and net potion gains from *Alchemize*. Healing already affects final HP. Temporary buffs and later reward choices earn no allowance.

**保护金币** and **避免诅咒** have separate budgets from −99 to 0 HP. Each defaults to −5. All else equal, the solver will spend up to and including 5 HP to avoid one loss. Set a budget to 0 to spend no extra HP.

- Each Looter or Mugger who escapes with recoverable stolen gold counts once. Recovered gold incurs no penalty.
- Writhing Mass counts only when *Parasite* enters your permanent deck. Existing curses, temporary cards and curses blocked by *Omamori* do not count. *Darkstone Periapt*, *Ceramic Fish* and *Du-Vu Doll* keep their actual effects without earning a growth allowance. The route summary shows any new curses.

## Source code

Click the star at the bottom of **设置** (Settings) to open [SpireSolver](https://github.com/MOGUUUUUU/SpireSolver).

## Troubleshooting

If a mod is flagged as unsupported, try disabling it in ModTheSpire and restarting the game. To report an issue, open **设置** and select **导出日志**. Check the ZIP in `%USERPROFILE%\sts1-battle-solver\reports` before sharing it. Remove usernames, local paths, save data and other personal information before sharing.
