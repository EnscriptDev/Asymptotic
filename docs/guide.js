// The screenshots remain direct links with scripting disabled.
const preview = document.querySelector('.preview');
const shot = preview.querySelector('img');
const links = document.querySelectorAll('.guide figcaption a');
for (const link of links) {
  link.addEventListener('click', event => {
    if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    for (const other of links) other.removeAttribute('aria-current');
    link.setAttribute('aria-current', 'true');
    preview.href = shot.src = link.href;
    shot.alt = link.dataset.alt;
  });
}
