# 黑光：进化 Forge 1.2.0 兼容修复 r4

| 文件 | 适用场景 |
| --- | --- |
| `compat-r4-cumulative.patch` | 从官方发布源码复现 r4，包含前几轮修复 |
| `compat-r3-cumulative.patch` | 复现此前的 r3 |
| `spore-segments-only.patch` | 只审阅和提交这次的噬袭魔兼容改动 |
| `PR.md` | 可以粘贴进 GitHub 的噬袭魔 PR 正文 |
| `CHANGELOG.md` | 更新和验证记录 |

累计补丁基线为黑光的 `v1.2.0-forge-1.20.1` 标签。用 Java 17 和仓库的 Forge 构建流程即可从对应源码构建。

```sh
git switch --detach v1.2.0-forge-1.20.1
git apply --check /path/to/compat-r4-cumulative.patch
git apply /path/to/compat-r4-cumulative.patch
./gradlew assemble
```

交上游时，先在自己的 fork 基于最新 `forge-1.20.1` 开分支，用 `git apply --check` 检查单项补丁。已有的上游改动可能需要手工适配。噬袭魔原生崩溃也可单独反馈给孢子作者。

官方源码地址为 https://github.com/mengyuyuan/blacklight-evolution 。保留官方源码许可与资产声明。
