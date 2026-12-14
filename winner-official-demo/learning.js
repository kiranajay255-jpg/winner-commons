document.addEventListener('DOMContentLoaded', () => {
  document.querySelectorAll('.learning-controls').forEach(controls => {
    const root = controls.parentElement;
    const filter = () => {
      const query = controls.querySelector('[data-resource-search]').value.trim().toLowerCase();
      const category = controls.querySelector('[data-resource-filter]').value;
      let count = 0;
      root.querySelectorAll('.learning-card').forEach(card => {
        card.hidden = !!((query && !card.textContent.toLowerCase().includes(query)) || (category && card.dataset.resourceCategory !== category));
        if (!card.hidden) count++;
      });
      root.querySelector('[data-resource-empty]').hidden = count !== 0;
    };
    controls.addEventListener('input', filter);
    controls.addEventListener('change', filter);
  });
});
