(function () {
  'use strict';
  function mount() {
    const page = document.getElementById('projects');
    if (!page || !window.WinnerV2Modules || page.querySelector('[data-v2-panel="projects"]')) return;
    const panel = document.createElement('section');
    panel.className = 'v2-module-panel';
    panel.dataset.v2Panel = 'projects';
    panel.innerHTML = '<div><strong>项目工作台</strong><span class="v2-module-caption">项目状态与推进概览</span></div><button class="btn btn-primary" type="button">刷新项目数据</button><span class="v2-module-result">等待加载</span>';
    const result = panel.querySelector('.v2-module-result');
    panel.querySelector('button').addEventListener('click', async function () {
      result.textContent = '加载中…';
      try { const data = await window.WinnerV2Modules.getProjects(); const list = Array.isArray(data) ? data : (data.projects || data.data || []); result.textContent = '当前项目 ' + (Array.isArray(list) ? list.length : 0) + ' 个'; }
      catch (error) { result.textContent = '暂时无法加载'; }
    });
    page.insertBefore(panel, page.firstChild);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', mount); else mount();
})();
