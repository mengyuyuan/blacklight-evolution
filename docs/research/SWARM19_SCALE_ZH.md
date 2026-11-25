# Swarm 19｜舰船、飞机与地面载具的外形比例尺

**按 1 米 = 1 格做美术母版。** 福特号俯视轮廓建议取 **337 格长、甲板最宽 78 格、水线最宽 41 格**；伯克 Flight IIA 取 **155 格长、最宽 20 格、水线最宽 18 格**。福特号水面到飞行甲板的高度**未核实，留空**。下列小数格是模型尺寸，整格只是搭方块草模时的近似；都不是碰撞箱尺寸。

核查日期：2026-11-22。飞机按 **机长 × 展翼翼展 × 停放高度**，车辆按 **长 × 宽 × 高**；高度字段未注明顶部测点时，不自行解释为舱盖、车顶或天线顶。项目[载具坐标约定](../../src/main/resources/assets/blacklight/military/vehicle-models.json#L5-L30)为 `X` 向右、`Y` 向上、`Z` 向前，**1 格 = 16 个 ModelPart 单位**。因此表内的“长 × 宽 × 高”对应 `Z × X × Y`。换算用 `1 ft = 0.3048 m`、`1 in = 0.0254 m`。

## 舰船：最宽处要量在哪一层

| 舰型与量法 | 一手资料原值 | 1:1 模型（格） | 方块草模 |
|---|---:|---:|---:|
| 福特号 CVN-78：舰首至舰尾的外观全长 | 本舰舰史 `Length` 1,106 ft [①](#ship-sources) | 337.11 | 337 |
| 福特号：飞行甲板横向最宽处 | 本舰 `Flight Deck Width` 256 ft；舰籍 `Extreme Beam` 同值 [①②](#ship-sources) | 78.03 | 78 |
| 福特号：水面与舰壳交线的最宽处 | 舰籍 `Waterline Beam` 134 ft [②](#ship-sources) | 40.84 | 41 |
| 福特号：水面至飞行甲板**上表面**的垂直距离 | **未知**。本舰舰史只写 `Height: 134 feet`，未给上下测点 [①](#ship-sources) | — | — |
| 伯克级 Flight IIA：首尾总长，以首舰 USS Oscar Austin（DDG-79）核对 | 海军分批次表 509½ ft；本舰舰籍按整英尺记 `Overall Length` 510 ft [③④](#ship-sources) | 155.30 | 155 |
| Flight IIA：最大外宽／水线最大宽 | DDG-79 舰籍分别写 `Extreme Beam` 66 ft、`Waterline Beam` 59 ft [④](#ship-sources) | 20.12／17.98 | 20／18 |

福特号有两份官方长度：旧舰籍另列 `Overall Length` **1,092 ft（332.84 m）**、`Waterline Length` **1,040 ft**。两来源没有解释全长差异；本表做外观选本舰公布的 1,106 ft，**不把 1,092 ft 改称水线长**。同样，伯克级资料简表所写的 `Beam: 59 ft` 对应 DDG-79 的水线宽；画完整俯视剪影取 66 ft。两舰表中的宽都是**最大值**，不表示首尾也有这么宽。

<a id="ship-sources"></a>
**舰船原始资料：** ① [美国海军航空兵大西洋司令部：CVN-78 本舰舰史与事实栏](https://www.airlant.usff.navy.mil/Organization/Aircraft-Carriers/USS-Gerald-R-Ford-CVN-78/Command-History/)；② [美国海军舰籍 NVR：CVN-78，Physical Characteristics（2019 存档）](https://web.archive.org/web/20191103094835id_/https://www.nvr.navy.mil/SHIPDETAILS/SHIPSDETAIL_CVN_78_4524.HTML)；③ [美国海军：USS Oscar Austin，本舰 About Us 的分批次尺寸](https://www.surflant.usff.navy.mil/Organization/Operational-Forces/Destroyers/USS-Oscar-Austin-DDG-79/About-Us/)；④ [美国海军舰籍 NVR：DDG-79，Physical Characteristics（2017 存档）](https://web.archive.org/web/20170204001929id_/http://www.nvr.navy.mil/SHIPDETAILS/SHIPSDETAIL_DDG_79_1344.HTML)。

## 飞机：同一把尺量展翼状态

| 机型 | 模型长 × 翼展 × 高（米 = 格） | 量法与一手来源 |
|---|---:|---|
| F/A-18E Super Hornet，单座舰载型 | **18.3 × 13.7 × 4.9** | 采用[波音 Super Hornet 规格栏](https://www.boeing.com/defense/fighters-and-bombers/fa-18-super-hornet-and-ea-18-growler)的公制数。[美国海军 E/F 表](https://www.navair.navy.mil/product/FA-18EF-Super-Hornet)写 18.5 × 13.68 × 4.87 m；两者同意翼展为 44.9 ft。不要取同名旧型 Hornet A–D 的表。 |
| F-35C Lightning II，舰载型 | **15.7 × 13.1 × 4.48** | [洛克希德·马丁三型对照，C 栏](https://view.ceros.com/lockheed-martin/f-35-variants)；[C 型产品卡](https://www.f35.com/content/dam/lockheed-martin/aero/f35/documents/F-35C%20Product%20Card.pdf)列 51.5 ft 长、43 ft 展翼。[厂方说明](https://www.f35.com/f35/news-and-features/everything-you-need-to-know-about-the-f-35c.html)确认翼尖可折；13.1 格不是折翼停放宽。 |
| F-35A Lightning II，陆基型 | **15.7 × 10.7 × 4.38** | [洛克希德·马丁三型对照，A 栏](https://view.ceros.com/lockheed-martin/f-35-variants)；[美国空军 A 型规格](https://www.af.mil/About-Us/Fact-Sheets/Display/Article/478441/f-35a-lightning-ii/)。和 C 型按相同机长摆放，C 型总翼展多 **2.4 格**，即左右翼尖各多约 1.2 格。 |
| A-10C Thunderbolt II | **16.26 × 17.53 × 4.47** | [美国空军 A-10C 规格](https://www.af.mil/About-Us/Fact-Sheets/Display/Article/104490/a-10c-thunderbolt-ii/)列长 53 ft 4 in、翼展 57 ft 6 in、高 14 ft 8 in。本表统一从这组英制数换算；原页括注的 16.16 × 17.42 × 4.42 m 与之略有出入。此机展翼时**比机身长约 1.27 格**。 |

## 地面载具：车体、整车与项目原型分开量

项目的[玩法注册表](../../src/main/resources/data/blacklight/military/vehicles.json)只称运输车为 `truck`；[美术来源表](../../art/military-vehicles/vehicle-authoring.json#L4-L22)明确用 **Oshkosh MTVR MK23/MK25 Standard Cargo** 作尺寸参考。该表原有 `tank` 和 `apc` 的参照分别是 Leopard 2 A8 和 Lynx KF41；下列 M1A2、M2A3 是本轮新增的**美军比例参考**，不是对现有模型身份的认定。

| 对象与测量状态 | 原始尺寸 | 1:1 模型（米 = 格） | 怎样用于外形 |
|---|---|---:|---|
| M1A2 Abrams：炮管朝前的整车 | 387 × 144 × 93.5 in；[GDLS 制造商 M1A2 规格卡，`Size/Weight`](https://international.gdls.com/english/products/ABRAMS/M1A2.pdf) | **9.83 × 3.66 × 2.37** | 9.83 从车尾量到前方炮口；别拿来拉长履带车体。2.37 是厂家 `Height` 的换算，卡片未说明最高测点，不能当成所有车顶附件的顶高。 |
| M1A2：**仅车体长度参考** | 312 in；[美陆军／海军 TB 55-46-1，PDF 第 312 页，T13305 项 02](https://web.archive.org/web/20241206101009id_/https://www.sddc.army.mil/sites/TEA/Functions/SystemsIntegration/DataAndSysManagement/Documents/TB%2055-46-1%20-%202023.pdf#page=312) | **约 7.92 长**（草模 8） | 312 in 是不含炮管、且移除部分外附件后的实列全长，可作车体壳前后端的**近似**。它不是单独标为 `hull length` 的原厂净壳测量；不要借用该状态的缩减宽度来做完整外观。 |
| M2A3 Bradley，带装甲整车 | 258 × 131 × 142 in；[同一军方尺寸表，PDF 第 123 页，F60564 项 01](https://web.archive.org/web/20241206101009id_/https://www.sddc.army.mil/sites/TEA/Functions/SystemsIntegration/DataAndSysManagement/Documents/TB%2055-46-1%20-%202023.pdf#page=123) | **6.55 × 3.33 × 3.61** | 此行明确写 `M2A3`、`WITH ARMOR`。3.61 是该构型整车外廓高；原表未把顶部测点拆开，不能用这个值把整个载员舱拉高。 |
| MTVR MK23/MK25 Standard Cargo，标准货车型 | 8,023 × 2,489 × 3,556 mm；[Oshkosh 原厂规格表第 2 页](https://oshkoshdefense.com/wp-content/uploads/2018/12/MTVR_StndCargo_SS_6-13-11.pdf#page=2) | **8.023 × 2.489 × 3.556** | 采用厂家常规 `Height`；另列的 `Reducible Height` 2.489 m 是降低后的高度，不是平时的车高。两车型共用这张标准货车表。 |

**缩尺验看：** 同屏 1:1 草模里，MTVR（8.02 格）应与 M1A2 **车体**（约 7.92 格）几乎等长，但明显短于炮管朝前的整车（9.83 格）；F-35A 和 F-35C 的区别则主要看翼展。保留小数再搭模型，比把所有轴各自取整更容易看出这些差别。

**`.20` 外观补记。** 福特号侧舷参考美国海军摄影 Jackson Adkins 的 [221009-N-TL968-1248，2022-10-09](https://www.dvidshub.net/image/7456587/straight-transit)。对照了右舷靠后的舰岛、多层驾驶台外沿、浅灰色舷侧的外挑平台和舰艏外飘轮廓。照片只用于观察，没有导入其像素；外壳未公开测点的垂向尺寸仍属近似。飞机以米绘制截面、展翼平面与起落架，机首至机尾、翼尖间及地面至最高点按上表检查。
