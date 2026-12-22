黑光进化 1.40 时装兼容补丁 1.0.0
适用 Minecraft 1.20.1 Forge，黑光进化 1.40 原版安装包。
退出游戏，把补丁和原有的黑光 1.40、GeckoLib 一起留在客户端 mods 里。
重新进入游戏，在黑光模式人形下试穿。先脱去遮挡时装的装备，选好后点完成，再按 F5。
换成已含修复的开发包或其他版本时请移除此补丁。服务端无需添加。

本补丁只处理未注册的皮肤模型名。有效的细臂、宽臂、第三方模型和皮肤贴图照常使用。
未注册的模型首次回退时，日志会出现 BlacklightWardrobe 和 unregistered skin model。
不会更改皮肤站、账号、战甲遮挡、隐身、变形、外观共享规则或 YSM 自定义骨架。

This is a client-only fix for the stock Minecraft 1.20.1 Forge edition of Blacklight 1.40.
Keep the base mod. Remove this addon when switching builds. No server installation.
Source is included. To rebuild, use JDK 17, Python 3 and the Forge 47.4.10 development
classpath for 1.20.1, including Mixin and SLF4J. Set WARDROBE_CLASS_PATH to this path list,
then run python build.py with the original Blacklight 1.40 Forge JAR as its only argument.
License follows Blacklight's GPL-3.0-only.
