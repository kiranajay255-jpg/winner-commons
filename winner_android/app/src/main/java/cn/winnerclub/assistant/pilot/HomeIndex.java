package cn.winnerclub.assistant.pilot;

import java.util.Locale;

/** Stable keys only. Never persist titles of documents, members or assignments here. */
final class HomeIndex {
    static final String[] TABS={"今天","协作","资料","我的"};
    static final String[][] ITEMS={
        {"space","个人工作空间","小 Win · 搜索与资料问答","全局搜索 备份 恢复 思维导图 OCR 拍照制卡"},
        {"study","学习中心","复习计划、记忆卡与知识图谱","学习热力图 间隔重复 成长"},
        {"campus","校园课表","课程、考试和重复日程","校园空间 单双周 调课"},
        {"match","约时间","选择空档 · 导入空闲码","智能空闲匹配 会议安排 投票"},
        {"notes","知识笔记","本机加密 · 关联和版本","笔记 标签 知识空间"},
        {"minutes","会议纪要","提取行动项并复核","会议记录 待办 小 Win"},
        {"focus","番茄航班","登机牌 · 航线 · 飞行护照","计时 专注空间 番茄钟 成果记录"},
        {"plan","全部待办","个人工作空间 · 日程和群任务","我的待办 个人计划"},
        {"add","新建计划","写下一件要做的事","添加个人计划"},
        {"week","七日看板","按天查看本周安排","周历"},
        {"gantt","项目甘特图","按项目查看排期","进度"},
        {"report","小 Win 周报","回顾个人计划","本周回顾"},
        {"groups","固定群","加入、重连与管理群凭证","我的固定群 扫码 任务反馈"},
        {"temp","临时协作","扫码或输入邀请","协作室"},
        {"ask","问小 Win","选择当前问题所用的资料","助手 知识库 智能台"},
        {"smart","管理智能台","运营、项目与会议纪要 · 需登录","工作流 运营驾驶舱 执行中心"},
        {"member","跨群助手","安排优先级与离线反馈","小 Win 群任务"},
        {"know","本机知识库","检索文档与引用来源","小 Win 连续追问 引用简报"},
        {"library","资源中心","文件、收藏、标签与版本","学习资源 下载"},
        {"draft","草稿与灵感","在本机加密保存","笔记 创作"},
        {"club","本机管理室","解锁后登录业务账号","管理库 运营驾驶舱 执行中心"},
        {"projects","项目管理","管理库 · 需登录","项目空间"},
        {"competitions","比赛管理","管理库 · 需登录","查赛事 赛事日历"},
        {"todos","待办中心","管理库 · 需登录","业务待办"},
        {"community","论坛与交流","管理库 · 需登录","帖子"},
        {"governance","积分与兑换","管理库 · 需登录","积分与兑换治理 商城 商品"},
        {"devices","设备与同步","在线访问或交换副本","连接设置"},
        {"host","已配对电脑","访问在线平台 · 主机需运行","电脑配对 首次信任 CA"},
        {"lan","连接局域网平台","输入地址打开在线服务","在线主机"},
        {"wire","无线同步","交换本机副本 · 先停止电脑主机服务","增量同步 导出"},
        {"trust","可信设备","首次配对、备注或撤销 · 需授权","配对码"},
        {"offline","业务离线工作区","验证设备身份后打开","离线工作区 离线副本"},
        {"notify","群消息提醒","查看或修改提醒设置","开启提醒 管理提醒 订阅"},
        {"tools","专注与分组","计时、分组与积分计算预览","专注工具"},
        {"stars","星灯阵","每日一题","联动解谜"},
        {"games","益智角","24 点与记忆配对","小游戏"},
        {"privacy","数据与使用说明","本机存储、清理与联网范围","隐私"},
        {"layout","首页布局","切换个人与管理优先","管理视图 成员视图"},
        {"theme","工作台外观","工作台配色与封面","深色 浅色 壁纸 名言 节日 轮播"},
        {"classic","经典布局","恢复原版导航和全部入口","旧版"},
        {"all","全部功能","按名称或旧称查找","搜索"}
    };
    static String[] get(String key){
        for(String[] e:ITEMS)if(e[0].equals(key))return e;
        throw new IllegalArgumentException(key);
    }
    static boolean matches(String[] entry,String query){
        return fold(entry[1]+entry[2]+entry[3]).contains(fold(query));
    }
    private static String fold(String s){return s.toLowerCase(Locale.ROOT).replaceAll("\\s+","");}
}