# 我的云流自建影视仓库

通过云流源工坊自动提取并生成的自定义视频站点仓库

## CloudStream 安卓导入地址

- **repo.json 仓库地址**（复制到 CloudStream → 设置 → 扩展 → 添加仓库）：
  `https://raw.githubusercontent.com/AYEmoon777/cloudstream-custom-repo/main/repo.json`
- **一键唤起深链**：
  `cloudstreamrepo://https://raw.githubusercontent.com/AYEmoon777/cloudstream-custom-repo/main/repo.json`
- **plugins.json 插件索引**（由 GitHub Actions 编译发布至 `builds` 分支）：
  `https://raw.githubusercontent.com/AYEmoon777/cloudstream-custom-repo/builds/plugins.json`
- **GitHub Actions 编译状态**：
  https://github.com/AYEmoon777/cloudstream-custom-repo/actions

## 自动编译 `.cs3` 插件说明

本仓库已内置官方 CloudStream 3 Gradle 模板（`settings.gradle.kts`、`build.gradle.kts`、`gradle.properties`、`@CloudstreamPlugin` 入口及 `.github/workflows/build.yml`）。
每次推送后，GitHub Actions 会自动编译出可安装的 `.cs3` 插件包与最新的 `plugins.json`，并发布到 `builds` 分支。等待 Actions 变为绿色后，即可在 CloudStream 安卓版中通过上方 `repo.json` 地址直接导入安装使用。

## 已包含站点 (4)

- **低端影视** (`DdysProvider`) — https://ddys.run
- **洛雪TV** (`TvProvider`) — https://tv.lxyy.club
- **奈飞工厂** (`NetflixgcProvider`) — https://www.netflixgc.com
- **蛋蛋鸭** (`KankanyaProvider`) — https://kankanya.pro
