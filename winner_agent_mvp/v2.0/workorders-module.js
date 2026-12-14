(function () {
  'use strict';
  function mount() {
    const page = document.getElementById('tickets') || document.getElementById('tasks');
    if (!page || !window.WinnerV2Modules || page.querySelector('[data-v2-panel="workorders"]')) return;
    const panel = document.createElement('section');
    panel.className = 'v2-module-panel v2-module-panel-workorders';
    panel.dataset.v2Panel = 'workorders';
    panel.innerHTML = '<div><strong>任务工单中心</strong><span class="v2-module-caption">工单与执行任务统一入口</span></div><button class="btn btn-primary" type="button">刷新待办</button><span class="v2-module-result">等待加载</span>';
    const result = panel.querySelector('.v2-module-result');
    panel.querySelector('button').addEventListener('click', async function () {
      result.textContent = '加载中…';
      try { const [tickets, tasks] = await Promise.all([window.WinnerV2Modules.getTickets(), window.WinnerV2Modules.getTasks()]); const count = (x) => Array.isArray(x) ? x.length : ((x && (x.tickets || x.tasks || x.data)) || []).length; result.textContent = '工单 ' + count(tickets) + ' · 任务 ' + count(tasks); }
      catch (error) { result.textContent = '暂时无法加载'; }
    });
    page.insertBefore(panel, page.firstChild);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', mount); else mount();
})();
