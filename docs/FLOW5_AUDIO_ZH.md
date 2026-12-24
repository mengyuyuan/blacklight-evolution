# 1.60-flow.5 战斗声音制作记录

## 混音与触发

- 拳套保留硬壳碰撞的第一声，随后是沉重的冲击和逐渐消退的回振。五个重砸版本约 0.98 至 1.10 秒。肌肉强化用更快的拳风、短促的接触和回弹，适合连续出拳。保留原有刀锋挥空的五个金属声。
- 肩刺把穿刺、拔出、飞回、并入身体分开。每名施放者按各自的动作和时间控制主声与较轻的辅声。16 次同刻拔出请求在客户端收到 1 次主声与 1 次音量 20% 的辅声。回抽、并入各触发一次。伤害计算与吸收收益不依赖这个播放限制。
- 调整移动、变形、吸收分支、感染、护甲、盾牌、枪械和载具。五个持续声保留循环长度，单次声音保留自然尾音。双端使用相同的单声道 44.1 kHz Ogg Vorbis 文件。每个版本共改动 198 个声音事件的 770 个变体。
- 本次新增的十二组拟音使用 OpenAI Sound 制作，按材料和动作选段。与项目原有拟音做剪切、变速、频段调整、叠层、响度匹配和峰值管理。肩刺单独爆裂声未获得新素材，拔出这一拍沿用项目已有的四个 consume.quill_extract 变体重新处理。没有新增原作音频或音乐。

## 素材来源

- OpenAI Sound 提供本轮的新拟音，包括重物撞击、拳击、尖刺穿入、牵拉、回流、金属铸件、空气冲击、板甲、掠过、移动、户外枪声和旋翼。
- 项目已有武器及防御声音使用 StarNinjas 的 [20 Sword Sound Effects](https://opengameart.org/content/20-sword-sound-effects-attacks-and-clashes)、artisticdude 的 [Swishes Sound Pack](https://opengameart.org/content/swishes-sound-pack) 和 Philippe Groarke / Socapex 等贡献者的 [Punches, hits, swords and squishes](https://opengameart.org/content/punches-hits-swords-and-squishes)。前两者使用 CC0，后者使用 [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/)。相关衍生音效与含这些素材的试听沿用 CC BY-SA 3.0。完整上游署名保存在包内 META-INF/licenses/blacklight-audio/README.txt 和 Socapex-LICENSES.txt。
- 项目已有枪声和爆响另见 licenses/firearm-audio-CC0.txt，包含 rubberduck 的 [25 CC0 bang/firework SFX](https://opengameart.org/content/25-cc0-bang-firework-sfx)。其余既有素材的署名记录沿用项目原说明。
