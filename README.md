# 海外/成人库

按独立分类隔离管理的海外/成人站点仓库

## CloudStream 安卓导入地址

- **repo.json 仓库地址**（复制到 CloudStream → 设置 → 扩展 → 添加仓库）：
  `https://raw.githubusercontent.com/AYEmoon777/cloudstream-custom-repo/main/repo.json`
- **一键唤起深链**：
  `cloudstreamrepo://https://raw.githubusercontent.com/AYEmoon777/cloudstream-custom-repo/main/repo.json`
- **plugins.json 插件索引**（由 GitHub Actions 增量编译发布至 `builds` 分支）：
  `https://raw.githubusercontent.com/AYEmoon777/cloudstream-custom-repo/builds/plugins.json`
- **GitHub Actions 编译状态**：
  https://github.com/AYEmoon777/cloudstream-custom-repo/actions

## 自动增量编译 `.cs3` 插件说明

本仓库已内置官方 CloudStream 3 Gradle 模板（`settings.gradle.kts`、`build.gradle.kts`、`gradle.properties`、`module-hashes.json`、`@CloudstreamPlugin` 入口及 `.github/workflows/build.yml`）。
每次推送后，GitHub Actions 会自动对比 `module-hashes.json` 与 `builds` 分支缓存：**仅重新编译有改动的站点模块，未改动的站点直接复用已有 `.cs3` 插件且不递增版本号**。等待 Actions 变为绿色后，即可在 CloudStream 安卓版中通过上方 `repo.json` 地址直接导入安装使用。

## 已包含站点 (9)

- **javct.net** (`JavctNetProvider` v3) — https://javct.net
- **JAVCC.ME** (`JAVCCMEProvider` v3) — https://javcc.me
- **SEXTB.NET** (`SEXTBNETProvider` v3) — https://sextb.net
- **https://javfc2.xyz** (`JustAMomentProvider` v3) — https://javfc2.xyz
- **Javsaga** (`JavsagaProvider` v3) — https://javsaga.ninja
- **JavGG** (`JavGGProvider` v3) — https://javgg.net
- **MissAV** (`MissAVProvider` v3) — https://missav.ws
- **剧圈圈在线** (`JqqzxProvider` v1) — https://www.jqqzx.one
- **无码AV/日本AV线看** (`KanavProvider` v1) — https://kanav.ad
