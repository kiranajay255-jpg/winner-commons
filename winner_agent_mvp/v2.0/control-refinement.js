(function () {
  'use strict';
  const q = (selector, root = document) => root.querySelector(selector);
  const qa = (selector, root = document) => Array.from(root.querySelectorAll(selector));
  const esc = (value) => String(value == null ? '' : value).replace(/[&<>"']/g, (ch) => ({ '&':'&amp;', '<':'&lt;', '>':'&gt;', '"':'&quot;', "'":'&#39;' }[ch]));

  function navItem(page) { return qa('.nav-item').find((item) => (item.getAttribute('onclick') || '').includes("'" + page + "'")); }

  function mergeTaskTicketNavigation() {
    const task = navItem('tasks'); const ticket = navItem('tickets'); if (!task) return;
    task.textContent = '任务与工单'; task.dataset.v2Merged = 'tasks-tickets';
    if (ticket) { ticket.style.display = 'none'; ticket.setAttribute('aria-hidden', 'true'); }
  }

  function parseCsv(text) {
    return String(text || '').split(/\r?\n/).map((line) => line.split(',').map((cell) => cell.trim().replace(/^"|"$/g, ''))).filter((row) => row.some(Boolean));
  }

  function openCompetitionImport() {
    const input = document.createElement('input'); input.type = 'file'; input.accept = '.csv,text/csv'; input.addEventListener('change', () => { const file = input.files?.[0]; if (!file) return; const reader = new FileReader(); reader.onload = () => { const rows = parseCsv(reader.result); if (rows.length < 2) { alert('没有读到有效赛事记录'); return; } const headers = rows.shift().map((header) => ({ official_name:'official_name', 比赛名称:'official_name', short_name:'short_name', 简称:'short_name', level:'level', 级别:'level', category:'category', 类别:'category', official_deadline:'official_deadline', 官方截止日期:'official_deadline', materials:'materials', 赛事说明:'materials' }[header] || header)); const data = rows.map((row) => Object.fromEntries(headers.map((header, index) => [header, row[index] || '']))).filter((item) => item.official_name); showModal('导入比赛预览', '<p>即将导入 <strong>' + data.length + '</strong> 场比赛。</p><div class="table-wrap"><table><thead><tr><th>比赛名称</th><th>级别</th><th>截止日期</th></tr></thead><tbody>' + data.slice(0, 8).map((item) => '<tr><td>' + esc(item.official_name) + '</td><td>' + esc(item.level || '-') + '</td><td>' + esc(item.official_deadline || '-') + '</td></tr>').join('') + '</tbody></table></div>', async () => { let success = 0; for (const item of data) { const result = await apiPost('/api/competition/create', item); if (result.success) success += 1; } alert('已导入 ' + success + ' / ' + data.length + ' 场比赛'); loadCompetitions(); return true; }); }; reader.readAsText(file, 'utf-8'); }); input.click();
  }

  function openTicketImport() {
    const input = document.createElement('input'); input.type = 'file'; input.accept = '.csv,text/csv'; input.addEventListener('change', () => { const file = input.files?.[0]; if (!file) return; const reader = new FileReader(); reader.onload = () => { const rows = parseCsv(reader.result); if (rows.length < 2) { alert('没有读到有效工单记录'); return; } const headers = rows.shift().map((header) => ({ description:'description', 工单描述:'description', ticket_type:'ticket_type', 工单类型:'ticket_type', assignee:'assignee', 承办人:'assignee', expected_delivery:'expected_delivery', 预期交付:'expected_delivery', acceptance_criteria:'acceptance_criteria', 验收标准:'acceptance_criteria' }[header] || header)); const data = rows.map((row) => Object.fromEntries(headers.map((header, index) => [header, row[index] || '']))).filter((item) => item.description); showModal('导入工单预览', '<p>即将导入 <strong>' + data.length + '</strong> 条工单。</p><div class="table-wrap"><table><thead><tr><th>工单描述</th><th>类型</th><th>承办人</th></tr></thead><tbody>' + data.slice(0, 8).map((item) => '<tr><td>' + esc(item.description) + '</td><td>' + esc(item.ticket_type || '-') + '</td><td>' + esc(item.assignee || '待分配') + '</td></tr>').join('') + '</tbody></table></div>', async () => { let success = 0; for (const item of data) { const result = await apiPost('/api/ticket/create', item); if (result.success) success += 1; } alert('已导入 ' + success + ' / ' + data.length + ' 条工单'); loadTickets(); return true; }); }; reader.readAsText(file, 'utf-8'); }); input.click();
  }
  function addCompetitionImport() {
    const actions = q('#page-competitions .v2-page-actions'); if (!actions || q('.v2-competition-import', actions)) return;
    const button = document.createElement('button'); button.className = 'btn btn-gray btn-sm v2-competition-import'; button.textContent = '↥ 导入比赛'; button.dataset.competitionManage = ''; button.addEventListener('click', openCompetitionImport); actions.prepend(button);
  }

  function workTabs() {
    const page = q('#page-tasks'); if (!page || q('.v2-work-tabs', page)) return;
    const head = page.firstElementChild; if (head) { head.classList.add('v2-unified-head'); const title = q('h3', head); if (title) { const wrap = document.createElement('div'); wrap.innerHTML = '<div class="v2-work-kicker">WORKSPACE / TASKS & TICKETS</div>'; title.textContent = '任务与工单'; wrap.appendChild(title); head.insertBefore(wrap, head.firstChild); } const oldButton = q('button[onclick*="showCreateTaskModal"]', head); const actions = document.createElement('div'); actions.className = 'v2-work-actions'; const ticketButton = document.createElement('button'); ticketButton.className = 'btn btn-gray'; ticketButton.textContent = '新建工单'; ticketButton.dataset.ticketManage = ''; ticketButton.onclick = () => showCreateTicketModal(); const importButton = document.createElement('button'); importButton.className = 'btn btn-gray'; importButton.textContent = '↥ 导入工单'; importButton.onclick = openTicketImport; if (oldButton) { oldButton.textContent = '+ 新建任务'; actions.append(importButton, ticketButton, oldButton); oldButton.remove(); } else actions.append(importButton, ticketButton); head.appendChild(actions); }
    const tabs = document.createElement('div'); tabs.className = 'v2-work-tabs'; tabs.innerHTML = '<button class="v2-work-tab active" data-work-view="tasks">任务看板</button><button class="v2-work-tab" data-work-view="tickets">工单列表</button><button class="v2-work-tab" data-work-view="mine">我的待办</button><button class="v2-work-tab" data-work-view="done">已完成</button>'; page.insertBefore(tabs, page.children[1] || null);
    qa('[data-work-view]', tabs).forEach((button) => button.addEventListener('click', () => { qa('[data-work-view]', tabs).forEach((item) => item.classList.remove('active')); button.classList.add('active'); if (button.dataset.workView === 'tickets') { const item = navItem('tasks'); switchPage('tickets', item); } else { const item = navItem('tasks'); switchPage('tasks', item); filterTaskBoard(button.dataset.workView); } }));
  }

  function renderTaskBoard() {
    const page = q('#page-tasks'); const table = q('#tasksTable'); if (!page || !table || !table.rows.length || table.rows[0].cells.length < 4) return; let board = q('.v2-task-board', page); if (!board) { board = document.createElement('section'); board.className = 'v2-task-board'; table.closest('.card').after(board); }
    const columns = [['待认领','todo'],['进行中','doing'],['待审核','review'],['已完成','done']]; const groups = Object.fromEntries(columns.map(([title, key]) => [key, []])); Array.from(table.rows).filter((row) => row.cells.length >= 4 && !row.classList.contains('loading')).forEach((row) => { const cells = Array.from(row.cells); const status = cells[3].textContent.trim(); const key = /完成|关闭/.test(status) ? 'done' : /审核|验收/.test(status) ? 'review' : /进行|处理中/.test(status) ? 'doing' : 'todo'; groups[key].push({ title: cells[0].textContent.trim(), owner: cells[1].textContent.trim(), deadline: cells[2].textContent.trim(), status, actions: cells[4]?.innerHTML || '' }); });
    board.innerHTML = columns.map(([title, key]) => '<div class="v2-task-column" data-task-column="' + key + '"><h4>' + title + '<span>' + groups[key].length.toString().padStart(2, '0') + '</span></h4>' + groups[key].map((task) => '<article class="v2-task-card" data-status="' + key + '"><h5><span class="v2-task-dot"></span>' + esc(task.title) + '</h5><p>' + esc(task.owner || '待分配') + ' · 截止 ' + esc(task.deadline || '未设置') + '</p><div class="v2-task-meta"><span>' + esc(task.status || title) + '</span><span>执行中</span></div><div class="v2-task-actions">' + task.actions + '</div></article>').join('') + '</div>').join(''); table.closest('.card').classList.add('v2-task-table-fallback');
  }

  function filterTaskBoard(mode) { const board = q('.v2-task-board'); if (!board) return; qa('.v2-task-card', board).forEach((card) => { card.hidden = mode === 'done' ? card.dataset.status !== 'done' : mode === 'mine' ? !(typeof currentUser !== 'undefined' && currentUser && card.textContent.includes(currentUser.name || currentUser.username)) : false; }); }
  function init() { mergeTaskTicketNavigation(); addCompetitionImport(); workTabs(); renderTaskBoard(); const table = q('#tasksTable'); if (table) new MutationObserver(renderTaskBoard).observe(table, { childList: true, subtree: true }); }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init); else init();
})();
