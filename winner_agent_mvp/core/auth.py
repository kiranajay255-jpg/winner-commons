#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
Winner 青创社管理层助理 Agent - 用户认证模块
版本: V1.3
功能: 用户注册、登录、登出、会话管理、权限校验
"""

import json
import os
import hashlib
import secrets
import time
from datetime import datetime
from typing import Optional, Dict, List, Any
from .storage import Storage


class User:
    """用户对象"""
    def __init__(self, username: str = "", password_hash: str = "", salt: str = "",
                 role: str = "成员", name: str = "", department: str = "",
                 created_at: str = "", last_login: str = "",
                 phone: str = "", student_id: str = "", email: str = "",
                 avatar: str = "", signature: str = "", endorsement: str = "", invite_code: str = "", password_algo: str = "legacy_sha256"):
        self.username = username
        self.password_hash = password_hash
        self.salt = salt
        self.role = role  # 社长/副社长/部长/成员
        self.name = name
        self.department = department
        self.created_at = created_at or datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        self.last_login = last_login
        # V1.4.1 新增字段
        self.phone = phone
        self.student_id = student_id  # 学号/工号
        self.email = email
        self.avatar = avatar
        self.signature = signature
        self.endorsement = endorsement
        self.invite_code = invite_code  # 注册时使用的邀请码
        self.password_algo = password_algo

    def to_dict(self) -> Dict:
        return {
            "username": self.username,
            "password_hash": self.password_hash,
            "salt": self.salt,
            "role": self.role,
            "name": self.name,
            "department": self.department,
            "created_at": self.created_at,
            "last_login": self.last_login,
            "phone": self.phone,
            "student_id": self.student_id,
            "email": self.email,
            "avatar": self.avatar,
            "signature": self.signature,
            "endorsement": self.endorsement,
            "invite_code": self.invite_code,
            "password_algo": self.password_algo,
        }

    @classmethod
    def from_dict(cls, data: Dict) -> "User":
        return cls(
            username=data.get("username", ""),
            password_hash=data.get("password_hash", ""),
            salt=data.get("salt", ""),
            role=data.get("role", "成员"),
            name=data.get("name", ""),
            department=data.get("department", ""),
            created_at=data.get("created_at", ""),
            last_login=data.get("last_login", ""),
            phone=data.get("phone", ""),
            student_id=data.get("student_id", ""),
            email=data.get("email", ""),
            avatar=data.get("avatar", ""),
            signature=data.get("signature", ""),
            endorsement=data.get("endorsement", ""),
            invite_code=data.get("invite_code", ""),
            password_algo=data.get("password_algo", "legacy_sha256"),
        )


class AuthManager:
    """认证管理器"""

    # 角色权限等级
    ROLE_LEVELS = {
        "社长": 4,
        "副社长": 3,
        "部长": 2,
        "成员": 1
    }

    def __init__(self):
        # 数据目录：优先环境变量，其次当前工作目录（确保打包后可写）
        self.data_dir = os.environ.get("WINNER_AGENT_DATA_DIR", os.path.join(os.getcwd(), "data"))
        self.storage = Storage(self.data_dir)
        self.users_file = os.path.join(self.data_dir, "users.json")
        self.invite_codes_file = os.path.join(self.data_dir, "invite_codes.json")
        self.users = self._load_users()
        self.invite_codes = self._load_invite_codes()
        self.sessions = {}  # token -> {username, expire_at}
        self.session_timeout = 86400  # 24小时

        # 初始化默认管理员
        self._init_default_admin()

    def _load_users(self) -> Dict[str, User]:
        """加载用户数据"""
        try:
            data = self.storage.load_blob("users", {}, self.users_file)
            return {username: User.from_dict(udata) for username, udata in data.items()}
        except Exception as e:
            if os.environ.get('WINNER_AGENT_LOCAL_HOME'):
                raise RuntimeError('本地用户记录加载失败，已停止，未重建管理员。') from e
            print(f"加载用户数据失败: {e}")
        return {}

    def _save_users(self):
        """保存用户数据"""
        try:
            os.makedirs(self.data_dir, exist_ok=True)
            data = {username: user.to_dict() for username, user in self.users.items()}
            self.storage.save_blob("users", data)
        except Exception as e:
            print(f"保存用户数据失败: {e}")

    def _load_invite_codes(self) -> Dict[str, Dict]:
        """加载邀请码"""
        try:
            return self.storage.load_blob("invite_codes", {}, self.invite_codes_file)
        except Exception as e:
            print(f"加载邀请码失败: {e}")
        return {}

    def _save_invite_codes(self):
        """保存邀请码"""
        try:
            os.makedirs(self.data_dir, exist_ok=True)
            self.storage.save_blob("invite_codes", self.invite_codes)
        except Exception as e:
            print(f"保存邀请码失败: {e}")

    def generate_invite_code(self, creator: str = "", note: str = "") -> Dict[str, Any]:
        """生成邀请码（英文字母+数字，8位）"""
        import string
        chars = string.ascii_uppercase + string.digits
        code = ''.join(secrets.choice(chars) for _ in range(8))
        # 确保不重复
        while code in self.invite_codes:
            code = ''.join(secrets.choice(chars) for _ in range(8))

        self.invite_codes[code] = {
            "code": code,
            "creator": creator,
            "note": note,
            "created_at": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
            "used": False,
            "used_by": "",
            "used_at": "",
        }
        self._save_invite_codes()
        return {"success": True, "code": code, "message": "邀请码生成成功"}

    def validate_invite_code(self, code: str) -> Dict[str, Any]:
        """验证邀请码"""
        if not code:
            return {"success": False, "message": "邀请码不能为空"}
        code = code.upper().strip()
        if code not in self.invite_codes:
            return {"success": False, "message": "邀请码不存在"}
        if self.invite_codes[code].get("used"):
            return {"success": False, "message": "邀请码已被使用"}
        return {"success": True, "message": "邀请码有效", "code_info": self.invite_codes[code]}

    def use_invite_code(self, code: str, username: str) -> bool:
        """使用邀请码"""
        code = code.upper().strip()
        if code in self.invite_codes and not self.invite_codes[code].get("used"):
            self.invite_codes[code]["used"] = True
            self.invite_codes[code]["used_by"] = username
            self.invite_codes[code]["used_at"] = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
            self._save_invite_codes()
            return True
        return False

    def list_invite_codes(self) -> List[Dict]:
        """列出所有邀请码"""
        return list(self.invite_codes.values())

    def update_user_profile(self, username: str, updates: Dict) -> Dict[str, Any]:
        """更新用户个人信息"""
        if username not in self.users:
            return {"success": False, "message": "用户不存在"}
        user = self.users[username]
        allowed_fields = ["name", "department", "phone", "student_id", "email", "avatar", "signature", "endorsement"]
        for field in allowed_fields:
            if field in updates:
                setattr(user, field, updates[field])
        self._save_users()
        return {"success": True, "message": "个人信息更新成功"}

    def _init_default_admin(self):
        """初始化默认管理员账号"""
        if self.users:
            return  # Existing local users must never gain a recreated default administrator.
        if "admin" not in self.users:
            # 不再在源码中放置可公开推测的默认密码。
            initial_password = os.environ.get("WINNER_ADMIN_INITIAL_PASSWORD", "")
            if not initial_password:
                while True:
                    initial_password = secrets.token_urlsafe(18)
                    valid, _ = self.check_password_complexity(initial_password)
                    if valid:
                        break
                print("首次启动已生成初始管理员密码，请立即保存并修改：", initial_password)
            valid, msg = self.check_password_complexity(initial_password)
            if not valid:
                raise RuntimeError(f"WINNER_ADMIN_INITIAL_PASSWORD不符合密码策略：{msg}")
            admin = self._create_user_object(
                username="admin",
                password=initial_password,
                role="社长",
                name="系统管理员",
                department="社长团"
            )
            self.users["admin"] = admin
            self._save_users()

    def _hash_password(self, password: str, salt: str, algorithm: str = "pbkdf2_sha256") -> str:
        """密码哈希；新密码使用 PBKDF2，旧账号登录成功后自动升级。"""
        if algorithm == "pbkdf2_sha256":
            return hashlib.pbkdf2_hmac(
                "sha256", password.encode("utf-8"), bytes.fromhex(salt), 600_000
            ).hex()
        hashed = password + salt
        for _ in range(10000):
            hashed = hashlib.sha256(hashed.encode("utf-8")).hexdigest()
        return hashed

    def _create_user_object(self, username: str, password: str, role: str = "成员",
                            name: str = "", department: str = "") -> User:
        """创建用户对象（含密码哈希）"""
        salt = secrets.token_hex(16)
        password_hash = self._hash_password(password, salt, "pbkdf2_sha256")
        return User(
            username=username,
            password_hash=password_hash,
            salt=salt,
            role=role,
            name=name or username,
            department=department,
            password_algo="pbkdf2_sha256"
        )

    def create_user(self, username: str, password: str, role: str = "成员",
                    name: str = "", department: str = "") -> Dict[str, Any]:
        """由社长直接创建账号，不消耗公开注册邀请码。"""
        if not username or len(username) < 3 or len(username) > 32:
            return {"success": False, "message": "用户名长度必须为3-32个字符"}
        if not username.isalnum():
            return {"success": False, "message": "用户名只能包含字母和数字"}
        valid, message = self.check_password_complexity(password)
        if not valid:
            return {"success": False, "message": message}
        if role not in self.ROLE_LEVELS:
            return {"success": False, "message": "无效角色"}
        if username in self.users:
            return {"success": False, "message": "用户名已存在"}
        self.users[username] = self._create_user_object(username, password, role, name, department)
        self._save_users()
        user = self.users[username]
        return {"success": True, "message": "账号创建成功", "user": {
            "username": user.username, "role": user.role, "name": user.name,
            "department": user.department}}

    @staticmethod
    def check_password_complexity(password: str) -> tuple:
        """
        检查账号密码规则：仅允许数字和字母，长度8-64位。

        Returns:
            (is_valid: bool, message: str)
        """
        if len(password) < 8:
            return False, "密码长度至少8位"
        if len(password) > 64:
            return False, "密码不能超过64个字符"
        if not password.isalnum():
            return False, "密码只能包含数字和字母"
        return True, "密码格式符合要求"

    def register(self, username: str, password: str, role: str = "成员",
                 name: str = "", department: str = "",
                 phone: str = "", student_id: str = "", email: str = "",
                 invite_code: str = "") -> Dict[str, Any]:
        """
        用户注册（V1.4.1扩展：手机号、学号/工号、邀请码）

        Returns:
            {"success": bool, "message": str, "user": dict}
        """
        # 正式环境注册必须使用由管理层生成的邀请码。
        if not invite_code:
            return {"success": False, "message": "注册必须填写有效邀请码"}
        invite_result = self.validate_invite_code(invite_code)
        if not invite_result.get("success"):
            return {"success": False, "message": invite_result.get("message", "邀请码无效")}

        # 校验用户名
        if not username or len(username) < 3:
            return {"success": False, "message": "用户名至少3个字符"}
        if len(username) > 32:
            return {"success": False, "message": "用户名不能超过32个字符"}
        if not username.isalnum():
            return {"success": False, "message": "用户名只能包含字母和数字"}

        # 校验密码复杂度
        valid, msg = self.check_password_complexity(password)
        if not valid:
            return {"success": False, "message": msg}

        # 检查用户名是否已存在
        if username in self.users:
            return {"success": False, "message": "用户名已存在"}

        # 校验角色
        if role not in self.ROLE_LEVELS:
            return {"success": False, "message": f"无效角色，可选: {', '.join(self.ROLE_LEVELS.keys())}"}

        # 创建用户
        user = self._create_user_object(username, password, role, name, department)
        user.phone = phone
        user.student_id = student_id
        user.email = email
        user.invite_code = invite_code.upper().strip() if invite_code else ""
        self.users[username] = user
        self._save_users()

        # 使用邀请码
        if invite_code:
            self.use_invite_code(invite_code, username)

        return {
            "success": True,
            "message": "注册成功",
            "user": {
                "username": user.username,
                "role": user.role,
                "name": user.name,
                "department": user.department,
                "signature": user.signature,
                "phone": user.phone,
                "student_id": user.student_id,
                "email": user.email,
            }
        }

    def login(self, username: str, password: str) -> Dict[str, Any]:
        """
        用户登录

        Returns:
            {"success": bool, "message": str, "token": str, "user": dict}
        """
        if username not in self.users:
            return {"success": False, "message": "用户名或密码错误"}

        user = self.users[username]
        password_hash = self._hash_password(password, user.salt, user.password_algo)

        if not secrets.compare_digest(password_hash, user.password_hash):
            return {"success": False, "message": "用户名或密码错误"}

        if user.password_algo != "pbkdf2_sha256":
            user.salt = secrets.token_hex(16)
            user.password_algo = "pbkdf2_sha256"
            user.password_hash = self._hash_password(password, user.salt, user.password_algo)

        # 生成会话token
        token = secrets.token_hex(32)
        self.sessions[token] = {
            "username": username,
            "expire_at": time.time() + self.session_timeout
        }

        # 更新最后登录时间
        user.last_login = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        self._save_users()

        return {
            "success": True,
            "message": "登录成功",
            "token": token,
            "user": {
                "username": user.username,
                "role": user.role,
                "name": user.name,
                "department": user.department,
                "signature": user.signature,
                "role_level": self.ROLE_LEVELS.get(user.role, 1)
            },
            "must_change_password": not self.check_password_complexity(password)[0]
        }

    def logout(self, token: str) -> Dict[str, Any]:
        """用户登出"""
        if token in self.sessions:
            del self.sessions[token]
            return {"success": True, "message": "登出成功"}
        return {"success": False, "message": "会话不存在或已过期"}

    def verify_token(self, token: str) -> Optional[User]:
        """验证token，返回用户对象或None"""
        if not token:
            return None

        session = self.sessions.get(token)
        if not session:
            return None

        # 检查是否过期
        if time.time() > session["expire_at"]:
            del self.sessions[token]
            return None

        username = session["username"]
        return self.users.get(username)

    def get_user_by_token(self, token: str) -> Optional[Dict]:
        """获取当前登录用户信息"""
        user = self.verify_token(token)
        if not user:
            return None
        return {
            "username": user.username,
            "role": user.role,
            "name": user.name,
            "department": user.department,
            "signature": user.signature,
            "role_level": self.ROLE_LEVELS.get(user.role, 1),
            "created_at": user.created_at,
            "last_login": user.last_login
        }

    def change_password(self, username: str, old_password: str, new_password: str) -> Dict[str, Any]:
        """修改密码"""
        if username not in self.users:
            return {"success": False, "message": "用户不存在"}

        user = self.users[username]
        old_hash = self._hash_password(old_password, user.salt, user.password_algo)
        if not secrets.compare_digest(old_hash, user.password_hash):
            return {"success": False, "message": "原密码错误"}

        # 校验新密码复杂度
        valid, msg = self.check_password_complexity(new_password)
        if not valid:
            return {"success": False, "message": msg}

        # 重新哈希
        user.salt = secrets.token_hex(16)
        user.password_algo = "pbkdf2_sha256"
        user.password_hash = self._hash_password(new_password, user.salt, user.password_algo)
        self._save_users()

        return {"success": True, "message": "密码修改成功"}

    def list_users(self) -> List[Dict]:
        """列出所有用户（不含密码哈希）"""
        return [{
            "username": u.username,
            "role": u.role,
            "name": u.name,
            "department": u.department,
            "created_at": u.created_at,
            "last_login": u.last_login,
            "signature": u.signature
        } for u in self.users.values()]

    def delete_user(self, username: str, operator_role: str = "社长") -> Dict[str, Any]:
        """删除用户（仅社长可操作）"""
        if self.ROLE_LEVELS.get(operator_role, 0) < 4:
            return {"success": False, "message": "权限不足，仅社长可删除用户"}

        if username == "admin":
            return {"success": False, "message": "不能删除默认管理员账号"}

        if username not in self.users:
            return {"success": False, "message": "用户不存在"}

        del self.users[username]
        self._save_users()
        return {"success": True, "message": "用户已删除"}

    def update_user_role(self, username: str, new_role: str, operator_role: str = "社长",
                         department: str = None) -> Dict[str, Any]:
        """更新用户角色和所属部门（仅社长可操作）。"""
        if self.ROLE_LEVELS.get(operator_role, 0) < 4:
            return {"success": False, "message": "权限不足，仅社长可修改角色"}

        if new_role not in self.ROLE_LEVELS:
            return {"success": False, "message": f"无效角色，可选: {', '.join(self.ROLE_LEVELS.keys())}"}

        if username not in self.users:
            return {"success": False, "message": "用户不存在"}

        self.users[username].role = new_role
        if department is not None:
            self.users[username].department = department.strip()
        self._save_users()
        return {"success": True, "message": f"角色已更新为: {new_role}，部门已更新为: {self.users[username].department or '未设置'}"}

    def require_role(self, token: str, min_role: str = "成员") -> Optional[User]:
        """
        权限校验：验证token并检查角色等级是否达到最低要求

        Args:
            token: 会话token
            min_role: 最低要求角色

        Returns:
            用户对象（通过校验）或None（未通过）
        """
        user = self.verify_token(token)
        if not user:
            return None

        user_level = self.ROLE_LEVELS.get(user.role, 1)
        min_level = self.ROLE_LEVELS.get(min_role, 1)

        if user_level >= min_level:
            return user
        return None


# 全局实例
auth_manager = AuthManager()
