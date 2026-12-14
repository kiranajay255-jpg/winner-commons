"""
Winner Commons管理层助理 Agent - AI 服务模块
版本: V1.2
功能: 封装 兼容模型 API，提供 AI 草稿生成、智能分析、问答等能力
优化: Token用量统计、结果缓存、提示词精简、制度知识库
"""

import json
import os
import math
import urllib.request
import urllib.error
import hashlib
import time
from typing import Optional, Dict, List, Any


class AIService:
    """兼容聊天补全接口的 AI 服务封装"""

    def __init__(self):
        self._load_config()
        self.max_tokens = int(os.environ.get("COMMONS_AI_MAX_TOKENS", "4000"))
        self.temperature = float(os.environ.get("COMMONS_AI_TEMPERATURE", "0.7"))
        self.timeout = 60
        self.enabled = bool(self.api_key)

        # 用量统计（优先环境变量，其次当前工作目录，确保打包后可写）
        _data_dir = os.environ.get("WINNER_AGENT_DATA_DIR", os.path.join(os.getcwd(), "data"))
        self.usage_file = os.path.join(_data_dir, "ai_usage.json")
        self.usage_stats = self._load_usage()

        # 结果缓存（5分钟内相同输入复用）
        self.cache = {}
        self.cache_ttl = 300  # 5分钟

        # 制度知识库
        self.knowledge_base = {}
        self.kb_loaded = False

        # 精简版系统提示词（减少token）
        self.base_system_prompt = "依据授权材料起草。列出证据、未知项和风险。涉及决策由人确认，禁止编造事实。注明 AI 草稿。"

    def _load_config(self):
        """Only use the explicitly configured Commons provider; never inherit unrelated API keys."""
        self.api_key = os.getenv("COMMONS_AI_KEY", "")
        self.provider = "compatible"
        self.base_url = os.getenv("COMMONS_AI_URL", "").rstrip("/")
        self.model = os.getenv("COMMONS_AI_MODEL", "")
        if not (self.base_url.startswith("https://") and self.model):
            self.api_key = ""
        self.enabled = bool(self.api_key)

    def _load_usage(self) -> Dict:
        """加载用量统计"""
        try:
            if os.path.exists(self.usage_file):
                with open(self.usage_file, "r", encoding="utf-8") as f:
                    return json.load(f)
        except Exception:
            pass
        return {
            "total_calls": 0,
            "total_prompt_tokens": 0,
            "total_completion_tokens": 0,
            "total_tokens": 0,
            "by_function": {},
            "today": "",
            "daily_usage": {}
        }

    def _save_usage(self):
        """保存用量统计"""
        try:
            os.makedirs(os.path.dirname(self.usage_file), exist_ok=True)
            with open(self.usage_file, "w", encoding="utf-8") as f:
                json.dump(self.usage_stats, f, ensure_ascii=False, indent=2)
        except Exception:
            pass

    def _record_usage(self, function_name: str, usage: Dict):
        """记录单次调用用量"""
        today = time.strftime("%Y-%m-%d")
        if self.usage_stats.get("today") != today:
            self.usage_stats["today"] = today
            if today not in self.usage_stats["daily_usage"]:
                self.usage_stats["daily_usage"][today] = {
                    "calls": 0, "prompt_tokens": 0, "completion_tokens": 0, "total_tokens": 0
                }

        prompt_tokens = usage.get("prompt_tokens", 0)
        completion_tokens = usage.get("completion_tokens", 0)
        total_tokens = usage.get("total_tokens", prompt_tokens + completion_tokens)

        self.usage_stats["total_calls"] += 1
        self.usage_stats["total_prompt_tokens"] += prompt_tokens
        self.usage_stats["total_completion_tokens"] += completion_tokens
        self.usage_stats["total_tokens"] += total_tokens

        if function_name not in self.usage_stats["by_function"]:
            self.usage_stats["by_function"][function_name] = {
                "calls": 0, "prompt_tokens": 0, "completion_tokens": 0, "total_tokens": 0
            }
        bf = self.usage_stats["by_function"][function_name]
        bf["calls"] += 1
        bf["prompt_tokens"] += prompt_tokens
        bf["completion_tokens"] += completion_tokens
        bf["total_tokens"] += total_tokens

        du = self.usage_stats["daily_usage"][today]
        du["calls"] += 1
        du["prompt_tokens"] += prompt_tokens
        du["completion_tokens"] += completion_tokens
        du["total_tokens"] += total_tokens

        self._save_usage()

    def get_usage_stats(self) -> Dict:
        """获取用量统计"""
        today = time.strftime("%Y-%m-%d")
        today_usage = self.usage_stats.get("daily_usage", {}).get(today, {
            "calls": 0, "prompt_tokens": 0, "completion_tokens": 0, "total_tokens": 0
        })
        # The configured provider controls pricing.
        total_cost_estimate = today_cost_estimate = 0
        return {
            "total": {
                "calls": self.usage_stats.get("total_calls", 0),
                "prompt_tokens": self.usage_stats.get("total_prompt_tokens", 0),
                "completion_tokens": self.usage_stats.get("total_completion_tokens", 0),
                "total_tokens": self.usage_stats.get("total_tokens", 0),
                "cost_estimate_yuan": round(total_cost_estimate, 4)
            },
            "today": {
                "date": today,
                **today_usage,
                "cost_estimate_yuan": round(today_cost_estimate, 4)
            },
            "by_function": self.usage_stats.get("by_function", {}),
            "model": self.model,
            "pricing_note": "未计算费用，以服务商账单为准"
        }

    def _get_cache_key(self, messages: List[Dict], temperature: float, max_tokens: int) -> str:
        """生成缓存键"""
        content = json.dumps(messages, ensure_ascii=False, sort_keys=True)
        raw = f"{content}|{temperature}|{max_tokens}|{self.model}"
        return hashlib.sha256(raw.encode("utf-8")).hexdigest()


    def chat(self, messages: List[Dict[str, str]], system_prompt: str = None,
             temperature: float = None, max_tokens: int = None,
             function_name: str = "chat", use_cache: bool = True) -> Dict[str, Any]:
        """
        通用聊天补全接口（带缓存和用量统计）
        """
        if not self.enabled:
            return {
                "success": False, "content": "",
                "error": "AI服务未启用：未配置兼容模型 API Key。",
                "usage": {}, "cached": False
            }

        temp = temperature if temperature is not None else self.temperature
        mt = max_tokens if max_tokens is not None else self.max_tokens

        # 检查缓存
        if use_cache:
            cache_key = self._get_cache_key([self.base_url, system_prompt or self.base_system_prompt, messages], temp, mt)
            if cache_key in self.cache:
                cached = self.cache[cache_key]
                if time.time() - cached["timestamp"] < self.cache_ttl:
                    return {**cached["result"], "cached": True}
                else:
                    del self.cache[cache_key]

        try:
            url = f"{self.base_url}/chat/completions"
            full_messages = []
            if system_prompt:
                full_messages.append({"role": "system", "content": system_prompt})
            else:
                full_messages.append({"role": "system", "content": self.base_system_prompt})
            full_messages.extend(messages)

            payload = {
                "model": self.model,
                "messages": full_messages,
                "temperature": temp,
                "max_tokens": mt,
                "stream": False,
            }

            data = json.dumps(payload).encode("utf-8")
            req = urllib.request.Request(url, data=data, method="POST")
            req.add_header("Content-Type", "application/json")
            req.add_header("Authorization", f"Bearer {self.api_key}")

            class NoRedirect(urllib.request.HTTPRedirectHandler):
                def redirect_request(self, *args, **kwargs):
                    return None

            with urllib.request.build_opener(NoRedirect).open(req, timeout=self.timeout) as resp:
                result = json.loads(resp.read().decode("utf-8"))

            content = result["choices"][0]["message"]["content"]
            usage = result.get("usage", {})

            self._record_usage(function_name, usage)

            response = {
                "success": True, "content": content, "error": "",
                "usage": usage, "cached": False
            }

            # 存入缓存
            if use_cache:
                self.cache[cache_key] = {"result": response, "timestamp": time.time()}

            return response

        except urllib.error.HTTPError as e:
            return {"success": False, "content": "", "error": f"模型服务 HTTP {e.code}", "usage": {}, "cached": False}
        except Exception:
            return {"success": False, "content": "", "error": "请检查模型配置及服务可用性", "usage": {}, "cached": False}

    # ========== V1.2 制度知识库（TF-IDF 检索） ==========

    def _tokenize(self, text: str) -> List[str]:
        """中文分词：使用字符bigram+trigram，混合单字"""
        text = text.lower().strip()
        tokens = []
        # 单字
        for ch in text:
            if '\u4e00' <= ch <= '\u9fff' or ch.isalnum():
                tokens.append(ch)
        # bigram
        for i in range(len(text) - 1):
            gram = text[i:i+2]
            if any('\u4e00' <= c <= '\u9fff' for c in gram):
                tokens.append(gram)
        # trigram
        for i in range(len(text) - 2):
            gram = text[i:i+3]
            if any('\u4e00' <= c <= '\u9fff' for c in gram):
                tokens.append(gram)
        return tokens

    def _compute_tf(self, tokens: List[str]) -> Dict[str, float]:
        """计算词频（归一化）"""
        if not tokens:
            return {}
        tf = {}
        for t in tokens:
            tf[t] = tf.get(t, 0) + 1
        total = len(tokens)
        return {k: v / total for k, v in tf.items()}

    def load_knowledge_base(self):
        """加载制度文件知识库并预计算TF-IDF索引"""
        if self.kb_loaded:
            return

        kb_dir = os.environ.get('WINNER_AGENT_KNOWLEDGE_DIR')
        if not kb_dir:
            kb_dir = os.path.join(os.getcwd(), "extracted")
            if not os.path.exists(kb_dir):
                kb_dir = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "..", "extracted")
            if not os.path.exists(kb_dir):
                kb_dir = os.path.join(os.getcwd(), "knowledge")
            if not os.path.exists(kb_dir):
                kb_dir = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "knowledge")

        self.knowledge_base = {}
        all_chunks = []  # [(source, chunk_index, content, tokens, tf)]

        if os.path.exists(kb_dir):
            for filename in sorted(os.listdir(kb_dir)):
                if filename.endswith(".txt"):
                    filepath = os.path.join(kb_dir, filename)
                    try:
                        with open(filepath, "r", encoding="utf-8") as f:
                            content = f.read()
                        chunks = self._chunk_text(content, 500)
                        doc_chunks = []
                        for i, chunk in enumerate(chunks):
                            tokens = self._tokenize(chunk)
                            tf = self._compute_tf(tokens)
                            doc_chunks.append({
                                "index": i,
                                "content": chunk[:800],
                                "tokens": tokens,
                                "tf": tf
                            })
                            all_chunks.append((filename, i, chunk, tokens, tf))
                        self.knowledge_base[filename] = {
                            "title": filename.replace(".txt", ""),
                            "chunks": doc_chunks,
                            "full_text": content[:3000]
                        }
                    except Exception:
                        pass

        # 计算IDF（逆文档频率）
        doc_count = len(all_chunks)
        self.kb_idf = {}
        if doc_count > 0:
            df = {}  # 文档频率
            for _, _, _, tokens, _ in all_chunks:
                unique_tokens = set(tokens)
                for t in unique_tokens:
                    df[t] = df.get(t, 0) + 1
            import math
            for t, d in df.items():
                self.kb_idf[t] = math.log((doc_count + 1) / (d + 1)) + 1

        # 预计算每个chunk的TF-IDF向量和模长
        self.kb_vectors = []
        for filename, idx, content, tokens, tf in all_chunks:
            tfidf = {}
            for t, freq in tf.items():
                idf = self.kb_idf.get(t, 1.0)
                tfidf[t] = freq * idf
            norm = math.sqrt(sum(v * v for v in tfidf.values())) if tfidf else 1.0
            self.kb_vectors.append({
                "source": self.knowledge_base[filename]["title"],
                "chunk_index": idx,
                "content": content[:800],
                "tfidf": tfidf,
                "norm": norm
            })

        self.kb_loaded = True
        self.kb_doc_count = doc_count

    def _chunk_text(self, text: str, chunk_size: int = 500) -> List[str]:
        """将文本按段落分块"""
        paragraphs = [p.strip() for p in text.split("\n") if p.strip()]
        chunks = []
        current = ""
        for p in paragraphs:
            if len(current) + len(p) > chunk_size and current:
                chunks.append(current)
                current = p
            else:
                current += "\n" + p if current else p
        if current:
            chunks.append(current)
        return chunks

    def search_knowledge_base(self, query: str, top_k: int = 3) -> List[Dict]:
        """TF-IDF余弦相似度检索知识库"""
        self.load_knowledge_base()
        if not self.kb_vectors:
            return []

        # 计算query的TF-IDF向量
        query_tokens = self._tokenize(query)
        query_tf = self._compute_tf(query_tokens)
        query_tfidf = {}
        for t, freq in query_tf.items():
            idf = self.kb_idf.get(t, 1.0)
            query_tfidf[t] = freq * idf
        query_norm = math.sqrt(sum(v * v for v in query_tfidf.values())) if query_tfidf else 1.0

        # 计算余弦相似度
        results = []
        for vec in self.kb_vectors:
            # 点积
            dot = 0.0
            for t, qv in query_tfidf.items():
                if t in vec["tfidf"]:
                    dot += qv * vec["tfidf"][t]
            # 余弦相似度
            similarity = dot / (query_norm * vec["norm"]) if (query_norm > 0 and vec["norm"] > 0) else 0.0

            if similarity > 0.02:  # 阈值过滤
                results.append({
                    "source": vec["source"],
                    "chunk_index": vec["chunk_index"],
                    "score": round(similarity, 4),
                    "content": vec["content"]
                })

        results.sort(key=lambda x: x["score"], reverse=True)
        return results[:top_k]

    def get_knowledge_base_stats(self) -> Dict:
        """获取知识库统计信息"""
        self.load_knowledge_base()
        return {
            "documents": len(self.knowledge_base),
            "chunks": len(self.kb_vectors),
            "vocabulary_size": len(self.kb_idf),
            "titles": [doc["title"] for doc in self.knowledge_base.values()]
        }

    def answer_policy_question_with_kb(self, question: str) -> Dict[str, Any]:
        """基于知识库的制度问答（V1.2增强）"""
        # 搜索知识库
        relevant = self.search_knowledge_base(question, top_k=3)

        if relevant:
            context = "\n\n".join([
                f"【来源：{r['source']}】\n{r['content']}"
                for r in relevant
            ])
            sources = [r["source"] for r in relevant]
        else:
            context = "（未在知识库中找到直接相关内容，请基于Winner Commons通用管理原则回答，并标注需核实）"
            sources = []

        prompt = f"""请根据以下社团制度文件内容，回答用户问题。引用时注明来源文件。信息不足时明确说明"根据现有资料无法确定"，不要编造。

相关制度内容：
{context}

用户问题：{question}

要求：
1.直接回答，引用相关条款并注明来源
2.涉及审批流程时说明审批角色和闸门编号
3.信息不足时说明需补充什么
4.末尾标注"AI草稿，需人工确认，具体以正式制度文件为准"。"""

        result = self.chat([{"role": "user", "content": prompt}],
                          temperature=0.3, function_name="policy_qa_kb")
        result["sources"] = sources
        result["kb_search_count"] = len(relevant)
        return result

    # ========== 原有功能（精简提示词） ==========

    def generate_project_proposal(self, project_name: str, goal: str = "",
                                   leader: str = "", direction: str = "") -> Dict[str, Any]:
        """生成项目立项申请书草稿"""
        prompt = f"""为以下项目生成立项申请书草稿，结构清晰专业，避免空泛。

项目：{project_name}
目标：{goal or '待补充'}
负责人：{leader or '待确认'}
方向：{direction or '待确认'}

包含8部分：1.简介(200字内) 2.市场痛点 3.方案与创新点 4.商业模式 5.团队分工 6.里程碑(3-6-12月) 7.风险应对 8.资金需求
信息不足标"【待补充】"，不编造数据。末尾标"AI草稿，需人工确认"。"""
        return self.chat([{"role": "user", "content": prompt}],
                        temperature=0.7, function_name="project_proposal")

    def generate_daily_report_narrative(self, report_data: Dict) -> Dict[str, Any]:
        """将结构化日报转化为文字简报"""
        # 精简数据，只传关键字段减少token
        compact = self._compact_report_data(report_data)
        prompt = f"""将以下社团管理日报数据转为500字内文字简报，适合管理层群发布。

日报数据：{json.dumps(compact, ensure_ascii=False)}

要求：1.开头一句话总结 2.突出红色风险和紧急截止 3.最多3个待拍板事项 4.今日3个最小行动 5.末尾标"AI辅助生成，数据需人工确认"。"""
        return self.chat([{"role": "user", "content": prompt}],
                        temperature=0.5, function_name="daily_report")

    def _compact_report_data(self, data: Dict) -> Dict:
        """精简日报数据，减少token使用"""
        compact = {}
        if "date" in data: compact["date"] = data["date"]
        if "red_risks" in data: compact["red_risks"] = data["red_risks"][:5]
        if "status_changes" in data: compact["status_changes"] = data["status_changes"][:5]
        if "missing_fields" in data: compact["missing_fields"] = data["missing_fields"][:5]
        if "today_top3" in data: compact["today_top3"] = data["today_top3"]
        if "pending_decisions" in data: compact["pending_decisions"] = data["pending_decisions"][:3]
        if "project_summary" in data: compact["project_summary"] = data["project_summary"]
        return compact if compact else data

    def generate_weekly_review_narrative(self, review_data: Dict) -> Dict[str, Any]:
        """将周度评审数据转化为文字周报"""
        prompt = f"""将以下社团周度项目评审数据转为800字内专业周报，适合社长团阅读。

评审数据：{json.dumps(review_data, ensure_ascii=False)[:3000]}

要求：1.本周运营概况 2.重点项目进展(红黄绿灯分别说明) 3.未来两周赛事节点 4.问题与风险 5.下周重点建议 6.末尾标"AI辅助生成，数据需人工确认"。"""
        return self.chat([{"role": "user", "content": prompt}],
                        temperature=0.5, function_name="weekly_review")

    def match_competition_project(self, competition_info: str,
                                   project_list: List[Dict]) -> Dict[str, Any]:
        """赛事-项目智能匹配"""
        # 精简项目列表，只传关键字段
        projects_text = "\n".join([
            f"- {p.get('name','未命名')}(负责人:{p.get('sole_leader','待确认')},方向:{str(p.get('goal',''))[:40]},阶段:{p.get('stage','未知')})"
            for p in project_list[:12]
        ])

        prompt = f"""根据赛事信息，从候选项目中推荐1-3个最匹配项目，按匹配度排序。

赛事：{competition_info}

候选项目：
{projects_text}

要求：1.每个项目说明匹配理由(方向/阶段/材料) 2.给出Go/No-Go建议和需补齐材料 3.无合适项目说明原因并给培育建议 4.末尾标"AI生成，需人工评估确认"。"""
        return self.chat([{"role": "user", "content": prompt}],
                        temperature=0.6, function_name="match_competition")

    def generate_competition_gonogo(self, competition_name: str,
                                     project_name: str, project_info: str) -> Dict[str, Any]:
        """生成赛事报名 Go/No-Go 五问评估"""
        prompt = f"""针对项目参加该赛事进行Go/No-Go五问评估。

赛事：{competition_name}
项目：{project_name}
项目信息：{project_info[:500]}

五维度评估(每项高/中/低+说明)：
1.方向匹配度 2.阶段适配度 3.材料完整度 4.团队投入度 5.战略价值
最后给综合建议(建议/有条件/不建议参赛)及关键补齐事项。
末尾标"AI生成，最终决策需人工确认"。"""
        return self.chat([{"role": "user", "content": prompt}],
                        temperature=0.5, function_name="gonogo")

    def answer_policy_question(self, question: str, context: str = "") -> Dict[str, Any]:
        """制度文件问答（兼容旧接口，优先使用知识库）"""
        if context:
            prompt = f"""根据以下制度上下文回答问题。上下文不足时说明"无法确定"，不编造。

上下文：{context[:1500]}
问题：{question}

要求：1.直接回答引用条款 2.涉及审批说明角色和闸门 3.信息不足说明需补充什么 4.末尾标"AI生成，以正式文件为准"。"""
            return self.chat([{"role": "user", "content": prompt}],
                            temperature=0.3, function_name="policy_qa")
        else:
            # 无上下文时使用知识库
            return self.answer_policy_question_with_kb(question)

    def generate_content_draft(self, content_type: str, project_info: str,
                               target_audience: str = "") -> Dict[str, Any]:
        """生成宣传内容草稿"""
        type_desc = {
            "新闻留档": "客观记录项目进展/获奖/活动，适合公众号和档案",
            "知识内容": "分享专业知识/经验/技术科普，适合小红书/知乎",
            "招募转化": "吸引新成员或合作，突出价值和成长机会，适合招新"
        }

        prompt = f"""为项目生成{content_type}类宣传内容草稿(500-800字)。

类型说明：{type_desc.get(content_type, '通用宣传')}
项目信息：{project_info[:500]}
受众：{target_audience or '社团成员及潜在参与者'}

要求：1.标题吸引人不夸大 2.结构清晰段落分明 3.事实基于项目信息，不确定标"待核实" 4.末尾标"AI草稿，需人工审核。宣传AI工作流暂缓，发布前须经G-04闸门审批"。"""
        return self.chat([{"role": "user", "content": prompt}],
                        temperature=0.8, function_name="content_draft")

    def check_api_status(self) -> Dict[str, Any]:
        """检查 API 连接状态"""
        if not self.enabled:
            return {"enabled": False, "model": self.model, "test_success": False, "error": "未配置API Key"}

        result = self.chat([{"role": "user", "content": "回复'连接正常'"}],
                          max_tokens=10, function_name="status_check", use_cache=False)
        return {
            "enabled": True, "model": self.model,
            "test_success": result["success"], "error": result.get("error", "")
        }


# 全局实例
ai_service = AIService()
