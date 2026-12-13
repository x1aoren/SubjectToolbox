# 江山时序 · 第三方资源说明

本目录是 [DeanChensj/jiangshan-map](https://github.com/DeanChensj/jiangshan-map) 的离线裁剪版，
随学科工具箱用于校园平板。完整条款见同目录 `LICENSE`（GPL-3.0）与上游仓库
`README_ZH.md` 的「数据来源与授权」一节。

## 许可要点

- 页面代码与上游自行整理的数据：**GPL-3.0**。
- 郡 / 州 / 府级边界（`prefecture` 图层）：源自 **CHGIS V6** 与
  **Robert M. Hartwell China Historical GIS**，**不适用 GPL-3.0**，
  上游注明「仅限学术、非商业用途，不得再分发」。
  本项目仅在校园内非商业使用，未获作者书面授权；公开上架或对外分发前
  必须取得作者及 CHGIS 条款允许的授权，或移除该图层后重新打包。
- 政权疆域轮廓源自 [aourednik/historical-basemaps](https://github.com/aourednik/historical-basemaps)（GPL-3.0），
  此后依据史籍手工重绘；一级政区、古地名、事件与人物年谱依据史籍整理。
- 地形晕渲基于 AWS Terrain Tiles（SRTM、GMTED2010、ETOPO1）渲染。
- 现代省界来自 DataV GeoAtlas（阿里云），按其条款使用。

引用格式：*CHGIS, Version: 6. © Fairbank Center for Chinese Studies of Harvard University
and the Center for Historical Geographical Studies at Fudan University, 2016.*

## 本目录相对上游的改动

- 只打包地图主页面与运行所需资源；专题长文、图志源数据、古琴音频、宣传图未包含。
- 移除顶部标注、雅乐、语言切换、GitHub、更多 / 关于 / 创作手记 / 留言勘误入口。
- 移除统计、反馈、分享海报与所有站外链接；WebView 仅放行 `content.stb.local`。
- 默认简体中文；左上角标题改为重置地图初始视图。
- 外围界面跟随 App 深浅色，地图本体保持浅色；补丁文件为 `css/stb-theme.css`
  与 `js/stb-host.js`。

学科工具箱项目：2025 届 2 班 胡城玮，非商业校园使用。