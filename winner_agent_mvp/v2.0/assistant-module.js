(function () {
  'use strict';
  function mount() {
    const page = document.getElementById('ai');
    if (!page || !window.WinnerV2Modules || page.querySelector('[data-v2-panel="assistant"]')) return;
    const panel = document.createElement('section');
    panel.className = 'v2-module-panel v2-module-panel-ai';
    panel.dataset.v2Panel = 'assistant';
    panel.innerHTML = '<div><strong>AI 助手状态</strong><span class="v2-module-caption">模型、技能与知识库连接状态</span></div><button class="btn btn-primary" type="button">检查状态</button><span class="v2-module-result">等待检查</span>';
    const result = panel.querySelector('.v2-module-result');
    panel.querySelector('button').addEventListener('click', async function () {
      result.textContent = '检查中…';
      try { const data = await window.WinnerV2Modules.getAIStatus(); result.textContent = data && data.success === false ? '需要关注' : 'AI 服务可用'; }
      catch (error) { result.textContent = '暂时无法连接'; }
    });
    page.insertBefore(panel, page.firstChild);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', mount); else mount();
})();
