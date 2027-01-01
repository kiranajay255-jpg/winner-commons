# Winner Commons

**把一次社团例会变成可追踪的项目、任务和交接记录。**

[English](README_EN.md) · [十分钟上手](docs/start.md) · [治理手册](docs/practice.md) · [技术与接口](docs/development.md) · [版本档案](docs/history.md)

从一张纸桥的承重实验开始。谁负责下一次测量？哪天交表，测几次才算完成？比赛提前收件，谁来确认报名？换届后，下一位负责人怎样看懂当时的决定？

Winner Commons 把这些问题放进同一个工作台。适合社团、实验室、竞赛团队、初创团队和社区组织先在一台电脑上试用，也可以只带走[项目卡和交接清单](docs/practice.md)。

![合成数据环境下的项目管理页，展示星灯地图和纸桥实验室](docs/assets/projects.png)

## 先选一条路径

| 我想做什么 | 从哪里开始 |
|---|---|
| 不写代码，先看一个对外网站 | 用浏览器打开 [官网示例](winner-official-demo/index.html)，或看[手机截图](docs/assets/site.png) |
| 体验管理端 | 按下方命令启动临时工作台，登录后进入「项目管理」 |
| 建一个空白组织、备份或换届 | [本机配置、维护与排错](docs/start.md) |
| 判断积分申请能否通过、哪些知识能交给 AI | [治理实践与演练](docs/practice.md) · [AI 使用边界](docs/ai.md) |
| 接手开发 | [架构、API 与测试](docs/development.md) · [移动端构建](docs/mobile.md) · [贡献说明](CONTRIBUTING.md) |

## 快速开始

在解压后的项目根目录打开终端，准备 Python 3.12。Windows PowerShell 执行以下命令。

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe run.py --demo
```

macOS 和 Linux 可使用以下命令。

```sh
python3.12 -m venv .venv
.venv/bin/python -m pip install -r requirements.txt
.venv/bin/python run.py --demo
```

打开 http://127.0.0.1:8080/ ，用户名为 `admin`，密码取自本次启动的终端。不要分享终端截图。按 Ctrl+C 退出。演示数据临时生成，正式空库请去掉 `--demo`。演示不需要模型密钥。

## 可以复用什么

- **项目与赛事**　一个项目可关联多项交付。负责人、协作人、交付物和验收标准分开记录，官方截止与内部节点分开管理。
- **贡献与审批**　固定有表决权的名单，处理利益冲突和重复提交。库存、冻结积分和退款各有记录。
- **知识与 AI**　先过滤访问权限，再检索和引用。小Win 负责拟稿，评审和发布交给人。
- **交接与离线协作**　保留论坛、公告、资源、快照交换和设备协作源码。Android 可构建试用版，[0.60.1 稳定性修复](docs/mobile-0601.md) · [0.60.0 使用手册](docs/mobile-060.md) · [维护交接](docs/maintenance-060.md) · [0.59.0 智能复盘与创造力激发](docs/mobile-059.md) · [0.58.0 智能工作流与团队效率](docs/mobile-058.md) · [0.57.0 智慧校园与学业规划](docs/mobile-057.md) · [0.56.0 主动回忆与深度阅读](docs/mobile-056.md) · [0.55.0 时间块与精力管理](docs/mobile-055.md) · [0.54.0 智能收集箱与每日重点](docs/mobile-054.md) · [0.53.0 我的工作台与每日探索](docs/mobile-053.md) · [0.52.0 个人日程与校园生活](docs/mobile-052.md) · [0.51.0 离线恢复与冲突核对](docs/mobile-0510.md) · [0.50.2 同步与提醒修复](docs/mobile-0502.md) · [0.50.1 稳定性修复](docs/mobile-0501.md) · [0.50.0 稳定维护版](docs/mobile-050.md) · [0.49.0 全场景互联](docs/mobile-049.md) · [0.48.0 无感协同](docs/mobile-048.md)提供自动保存、跨重启后台任务、浏览器提醒与新版工作台。[0.47.0 实时互联](docs/mobile-047.md)扩展业务编辑，增加办理草案、设备通知及冲突合并。[0.46.0 离线协同](docs/mobile-046.md)新增离线编辑、提交队列、设备留言及附件续传。[0.45.0 云工作区](docs/mobile-045.md)提供原站登录、离线查阅、后台更新和附件同步。[0.44.0 云端协同](docs/mobile-044.md)提供登录续用、前台增量交换和冲突复核。[0.43.0 本机解锁与协作](docs/mobile-043.md)提供可选生物识别、自托管加密版本和沉浸起飞。[0.42.0 自然交互](docs/mobile-042.md)新增情境提示、快捷前往、横滑操作和沉浸专注。[0.41.0 轻简首页](docs/mobile-041.md)新增单次授权草稿、周期检查、直连进度与航班回放。[0.40.0 消息与协作](docs/mobile-040.md)整合个人提醒、可信设备状态、定时任务和环球航线。[0.39.0 智能协作网络](docs/mobile-039.md)新增可信设备联动、首页拖排、旅行成就和个人名片。[0.38.0 智能体生态](docs/mobile-038.md)新增模板中心、本轮授权执行、加密目录备份、环球航线、作品封面及首页组件排序。[0.37.0 智能体工作流](docs/mobile-037.md)新增自定义角色与模板、个人自动备份、三维场景和作品集主题。[0.36.0 智能体工作空间](docs/mobile-036.md)新增任务编排、三维航班、作品网页与自动差量备份。[0.35.0 成长生态](docs/mobile-035.md)增加数字作品集、航班纪念票与分类恢复。[0.34.0 个人成长](docs/mobile-034.md)新增飞行护照、贡献档案和收件中心。[0.33.0 智能生活工作台](docs/mobile-033.md)增加每日简报、番茄航班、行动草稿和个人保险箱。[0.32.0 个人操作中心](docs/mobile-032.md)提供桌面组件、对话记忆、配对设备一键同步和历史恢复。[0.31.1 稳定性专项](docs/mobile-0311.md)增加恢复前副本、设备备注与合并确认。[0.31.0 个人工作空间](docs/mobile-031.md)新增资料问答、视觉制卡、导图、设备发现、后台任务与加密备份。[0.30.0 学习助手](docs/mobile-030.md)新增课程书架、自测、错题重练和无线增量同步。[0.29.0 学习中心](docs/mobile-029.md)新增间隔复习、知识图谱和加密课表交换。[0.28.0 校园空间](docs/mobile-028.md)新增课表、约时间、版本笔记、纪要和计时通知。[0.27.0 联合日程](docs/mobile-027.md)支持比赛倒计时、专注与本机成果记录。[0.26.0 工作流](docs/mobile-026.md)新增日历、收藏、草稿和原生填写。[0.25.0 原生详情与快捷创建](docs/mobile-025.md)支持按权限浏览记录。[0.24.0 极简工作台](docs/mobile-024.md)提供四栏导航和经典布局。[0.23.0 设备配对与电脑控制中心](docs/mobile-023.md)支持跨会话信任与撤销。[Android 0.22.0](docs/mobile-022.md)可发现附近的同库接收端。[Android 0.21.0](docs/mobile-021.md)支持电脑主动连接、最近地址复用和分类统计。[Android 0.20.0](docs/mobile-020.md)支持小Win追问、知识引用和个性化首页，iOS 尚待实机验证。

推荐先试用本机 Web 入口。它只监听回环地址。移动端、局域网部署和跨设备功能有各自的验证边界，详见[运行矩阵](docs/mobile.md)。这里未提供公网托管、生产安全保证或已签名安装包。

## 仓库地图

| 位置 | 内容 |
|---|---|
| [run.py](run.py)、[examples](examples) | 独立运行目录、演示数据和启动约束 |
| [winner_agent_mvp](winner_agent_mvp) | Python HTTP 服务、SQLite、治理与知识模块、原生 JavaScript 工作台 |
| [winner_android](winner_android) | Java、WebView、本机管理库和嵌入式 Python |
| [winner_ios](winner_ios) | SwiftUI / Swift Playgrounds 源码预览 |
| [winner-official-demo](winner-official-demo) | 独立静态网站与学习导航，只有虚构展示内容 |
| [docs](docs) | 案例、演进、使用与维护方法 |

## 来源与授权

本项目源于 Winner 青创社在组织治理、项目孵化和团队协作中的实践，由 **@kiranajay255-jpg 与 @LingXianKe** 合作开发。OpenAI GPT 辅助过方案推演、代码编写、测试、问题排查与文档整理。开发时使用 GPT 与运行时接入模型相互独立。

本仓库为独立整理的源码快照。旧记录通过[版本档案](docs/history.md)补录，未复制私有 Git 历史。原活动照片、真实名册、导师资料、项目文件、密钥和历史部署数据均不随包提供。

[更新记录](CHANGELOG.md) · [后续计划](ROADMAP.md) · [安全反馈](SECURITY.md) · [行为准则](CODE_OF_CONDUCT.md) · [MIT 许可](LICENSE) · [第三方声明](THIRD_PARTY.md)
