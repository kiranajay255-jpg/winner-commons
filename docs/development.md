# 架构、接口与开发

[启动与运维](start.md) · [移动端](mobile.md) · [实践](practice.md)

```mermaid
flowchart LR
  Browser[浏览器] --> Local[run.py 本机入口]
  Local --> HTTP[web_server.py]
  HTTP --> Engine[core 业务与权限]
  HTTP --> Gov[治理与社区]
  HTTP --> QA[助手与引用]
  Engine --> DB[(SQLite)]
  Gov --> DB
  QA --> DB
  QA -. 可选 .-> Model[外部模型]
  Phone[Android 本机库] --> Bridge[phone_engine.py]
  Bridge --> HTTP
  Site[独立展示站]
```

移动端箭头表示复用业务代码。默认的本机 Web 入口没有给手机开放 HTTP。官网示例独立，不读取内网数据。

## 一次写入如何走完

1. [入口](../run.py)先确定运行位置和配置，再导入服务。旧模块在导入时初始化存储，测试也必须先隔离环境。
2. [请求分派](../winner_agent_mvp/web_server.py)核对身份与角色。修改项目等写入需限制字段，不把令牌和认证上下文写成业务字段。
3. [业务引擎](../winner_agent_mvp/core/engine.py)创建项目与任务。[权限表](../winner_agent_mvp/core/permissions.py)维护角色层级和人工审核类别。成员、部长、副社长、社长是当前持久化角色值。变更时同时核对路由、服务、界面、旧数据和手机端。
4. [存储层](../winner_agent_mvp/core/storage.py)在 SQLite 保存对象。[治理服务](../winner_agent_mvp/governance.py)处理票决、账本、库存与回执，跨多记录的一致性不能拆成独立前端请求。
5. [工作台](../winner_agent_mvp/v2.0/index.html)提供入口，模块脚本增补交互。改动后检查空列表、角色差异、过期状态以及重复渲染。当前仍有较大的单文件路由与内联脚本。

## HTTP 最小参考

默认请求基址为 http://127.0.0.1:8080 。写请求使用 JSON，登录后的请求头使用 `Authorization: Bearer <本次会话令牌>`。不要把令牌放在 URL 中。仅供本地开发，接口仍会演进。

| 方法与路径 | 输入和用途 |
|---|---|
| POST /api/auth/login | username、password。成功时读取 token，失败时停止重试并检查输入 |
| GET /api/projects | 项目列表。业务侧保存项目 ID，避免用同名标题关联 |
| POST /api/project/create | name、goal、sole_leader。需要管理权限 |
| GET /api/tasks | 任务列表。核对 project_id 关联 |
| POST /api/task/create | name、leader、collaborators、deadline、deliverable、acceptance_criteria、dependencies、risks，可加 project_id |
| GET /api/competitions | 赛事及节点，核对 official_deadline 与 internal_deadline |
| POST /api/knowledge/ask | question。缺乏依据时也可能返回成功响应，检查 sources 和 grounded |

示例请求体，供项目创建路由使用。

```json
{"name":"折纸测试台","goal":"比较桥面结构","sole_leader":"伙伴甲"}
```

区分 HTTP 状态码与响应体 success。400 检查字段，401 重新登录，403 检查角色或来源，429 等待限流窗口。写入响应丢失时先查当前对象或回执；并非每个旧接口都支持幂等。可运行[入口集成测试](../winner_agent_mvp/tests/test_commons.py)查看真实客户端调用。

## 验证与扩展

在已激活的 Python 3.12 虚拟环境中，从仓库根目录执行以下命令。前端测试需要 Node.js。

```sh
python -m pip install -r requirements-dev.txt
python -m pytest -q
node winner_android/tests/test_workbench.cjs
node winner_android/tests/test_platform_drafts.cjs
```

增加任务字段时，先改模型与存储兼容默认值，再改校验、HTTP、卡片和手机字段白名单。用旧数据缺字段、无权限、同名对象、版本冲突和重复提交各测一遍。新增嵌入文件还要更新 [Android 清单](../winner_android/scripts/club-files.json)。项目没有附带真实数据迁移包，迁移前先在隔离副本演练。
