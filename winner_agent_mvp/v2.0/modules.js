/* Winner Assistant V2.0 module layer.
 * Keeps page capabilities grouped by product domain while the legacy HTML is
 * progressively decomposed into independent views.
 */
(function () {
  'use strict';

  const modules = {
    projects: {
      key: 'projects',
      title: '项目管理',
      routes: ['/api/projects', '/api/project/create', '/api/project/update'],
      pageNames: ['项目管理', '项目库']
    },
    assistant: {
      key: 'assistant',
      title: 'AI 助手',
      routes: ['/api/ai/status', '/api/ai/chat', '/api/ai/skills'],
      pageNames: ['小Win', '知识库与小Win', 'AI助手']
    },
    workorders: {
      key: 'workorders',
      title: '任务工单',
      routes: ['/api/tickets', '/api/ticket/create', '/api/tasks', '/api/task/create'],
      pageNames: ['工单管理', '任务管理']
    }
  };

  async function request(path, options) {
    const token = localStorage.getItem('token') || '';
    const headers = Object.assign({ Accept: 'application/json' }, options && options.headers);
    if (token) headers.Authorization = 'Bearer ' + token;
    const response = await fetch(path, Object.assign({}, options, { headers }));
    if (!response.ok) throw new Error('请求失败: ' + response.status);
    return response.json();
  }

  window.WinnerV2Modules = Object.freeze({
    modules: Object.freeze(modules),
    request,
    getProjects: () => request('/api/projects'),
    getAIStatus: () => request('/api/ai/status'),
    getTickets: () => request('/api/tickets'),
    getTasks: () => request('/api/tasks')
  });

  function annotateViews() {
    Object.values(modules).forEach((module) => {
      const page = document.getElementById(module.key);
      if (page) {
        page.dataset.v2Module = module.key;
        if (!page.querySelector('.v2-module-badge')) {
          const badge = document.createElement('span');
          badge.className = 'v2-module-badge';
          badge.dataset.state = 'ready';
          badge.textContent = 'V2.2 · ' + module.title;
          page.insertBefore(badge, page.firstChild);
        }
      }
      document.querySelectorAll('.nav-item').forEach((item) => {
        if (module.pageNames.indexOf(item.textContent.trim()) >= 0) item.dataset.v2Module = module.key;
      });
    });
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', annotateViews);
  else annotateViews();
})();
