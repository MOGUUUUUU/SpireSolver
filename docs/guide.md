# Player guide

English | [中文](guide.zh-CN.md)
[Installation](../README.md#install) · [Release notes](../CHANGELOG.md)

## Read a route
Wait for the opening draw. The panel groups actions by turn. Each verified step shows the running totals for this turn, including damage dealt, damage prevented, HP change and consumables used. **HP 变化** shows your HP change since the start of the plan followed by the projected total change. Positive values indicate healing. The summary lists consumables only when used, including automatic revivals and Omamori charges. Potion slots are numbered from the left.

## Control the search
- **自动搜索** starts a search when the board settles.
- **停止搜索** pauses the current search. **继续搜索** resumes it from the same position.
- **继续优化** keeps the verified win while looking for a better one. Use it before taking the first action.
- **药水** opens the potion policy panel. After changing a policy, use **重新搜索** to start over.
- **成长** sets the priority for Looter and Mugger fights. **血量优先** (default) favors more gold when HP and potion costs tie. **金币优先** maximizes net gold among winning routes, even if that costs HP or potions. The panel saves your choice.
- In other fights, HP still takes priority. With equal HP and potion costs, the solver favors collecting 25 gold from Wish or 30 from Wish+. The route summary shows nonzero gold changes. Thief fights include recoverable stolen gold and the normal gold reward.

![Potion settings](images/potions.png)

## Follow card positions
Selecting and deselecting a card with *Prepared* can move it to the end of the hand. A random discard can then pick a different card at the same index. Follow the indicated positions, including for duplicate cards.

If the board changes, wait for animations to finish and restart the search. Press **Home** to return to the current step.
