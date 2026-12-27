# Player guide

English | [中文](guide.zh-CN.md)
[Installation](../README.md#install) · [Release notes](../CHANGELOG.md)

## Read a route
Wait for the opening draw. The panel groups actions by turn. The active step uses its action color, including red for attacks and blue for skills. After verification, the right column shows ⚔️ damage dealt and ⚡ energy spent. A blue shield shows damage prevented when fully protected. If damage gets through, a red cracked shield shows HP lost to those hits. The 🧪 count appears only when a potion is used. **HP 变化** shows your HP change since the start of the plan followed by the projected net change after victory. Both route selection and the summary use HP after victory effects such as Burning Blood, Meat on the Bone and Self Repair. The solver may take a hit to trigger Meat on the Bone when doing so leaves you with more HP after combat. Positive values indicate healing. The summary lists consumables only when used, including automatic revivals and Omamori charges. Potion slots are numbered from the left.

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
