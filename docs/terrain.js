// Model in block coordinates. Positive X and Z point toward the viewer.
const canvas = document.querySelector('canvas');
const ctx = canvas.getContext('2d');
const reduced = matchMedia('(prefers-reduced-motion: reduce)');
const blocks = new Map();
const put = (x, y, z, color, kind = '') =>
  blocks.set([x, y, z].join(), {x, y, z, color, kind});
const noise = (x, z, y = 0) => {
  const v = Math.sin(x * 57 + z * 137 + y * 31) * 8301;
  return v - Math.floor(v);
};
function height(x, z) {
  const river = Math.abs(x - (6.2 + 1.9 * Math.sin(z * .58)));
  if (river < 1.45) return 0;
  const ridge = 5.4 - Math.hypot(x - 2, z - 3) * .86;
  const bank = 3.5 - Math.hypot(x - 11, z - 6) * .6;
  return Math.floor(Math.max(1, Math.min(river, Math.max(bank, ridge) + noise(x, z) * .85)));
}
for (let x = 0; x < 14; x++) {
  for (let z = 0; z < 14; z++) {
    const top = height(x, z);
    const radius = Math.hypot(x - 6.5, z - 6.5);
    if (radius > 8.86) continue;
    const floor = -Math.floor(9 - radius * .62 + noise(x, z) * 2);
    for (let y = floor; y <= top; y++) {
      const n = noise(x, z, y);
      if (y === 0 && top === 0) {
        put(x,y,z,n > .4 ? 0x52bace : 0x64c8d5,'water');
      } else if (y === top) {
        put(x,y,z,top === 1 && n > .72 ? 0xe8ca94 : n > .5 ? 0x9ed078 : 0x90c776);
      } else if (y >= top - 2) {
        put(x,y,z,n > .3 ? 0xb47a56 : 0xc48d62);
      } else {
        const ore = n > .947 && y < -2;
        put(x,y,z,ore ? 0x78e2c4 : n > .48 ? 0x788499 : 0x69778b);
      }
    }
  }
}
function fir(x,z,h) {
  const base = height(x,z);
  for (let i = 1; i < h; i++) put(x,base+i,z,0x915839);
  for (let i = 2; i <= h; i++) {
    const radius = i === h ? 0 : i === 2 && h >= 6 ? 2 : 1;
    for (let dx = -radius; dx <= radius; dx++) {
      for (let dz = -radius; dz <= radius; dz++) {
        if (Math.abs(dx)+Math.abs(dz) > radius + (i % 2)) continue;
        put(x+dx,base+i,z+dz,i === h ? 0x64b581 : (i%2 ? 0x40896c : 0x4a9d73));
      }
    }
  }
}
fir(2,3,6);
fir(2,7,4);
fir(10,3,5);
fir(11,8,4);
for (let x=2; x<=9; x++) put(x,2,10,0xd39c68);
for (const x of [3,8]) put(x,3,10,0xffb766,'lamp');

const cubes = Array.from(blocks.values());
const faceColor = (rgb, f) => {
  const values = [16,8,0].map(shift => Math.round(((rgb >> shift) & 255) * f));
  return 'rgb(' + values.join(',') + ')';
};
function face(points, fill) {
  ctx.beginPath();
  for (const [x,y] of points) ctx.lineTo(x,y);
  ctx.closePath();
  ctx.strokeStyle = ctx.fillStyle = fill;
  ctx.lineWidth = .75;
  ctx.stroke();
  ctx.fill();
}
// Precompute exposed faces. The camera stays in one octant.
for (const cube of cubes) {
  const {x,y,z,color} = cube;
  const empty = (i,j,k) => !blocks.has([i,j,k].join());
  cube.left = empty(x,y,z+1) && faceColor(color,.79);
  cube.right = empty(x+1,y,z) && faceColor(color,.57);
  cube.top = empty(x,y+1,z) && faceColor(color,1);
}
const visible = cubes.filter(b => b.left || b.right || b.top)
  .sort((a,b) => (a.x+a.z+a.y)-(b.x+b.z+b.y));
let target = 0, angle = 0, last = -100;
function render(t) {
  const scale = Math.min(devicePixelRatio,2);
  if (canvas.width !== Math.round(640*scale)) {
    canvas.width = Math.round(640*scale);
    canvas.height = Math.round(600*scale);
  }
  ctx.setTransform(scale,0,0,scale,0,0);
  ctx.clearRect(0,0,640,600);
  ctx.fillStyle = '#303c43';
  for(let i=32;i<640;i+=24) for(let j=12;j<600;j+=24) ctx.fillRect(i,j,1.8,1.8);
  angle += (target-angle)*.12;
  const yaw = Math.PI/4 + angle;
  const co = 24 * Math.cos(yaw), si = 24 * Math.sin(yaw);
  const project = (x,y,z) => [
    320+(x-6.5)*co-(z-6.5)*si,
    320+((x-6.5)*si+(z-6.5)*co)*.49-y*20+Math.sin(t*.0014)*5
  ];
  for (const b of visible) {
    const {x,y,z} = b;
    const a=project(x-.5,y,z-.5), r=project(x+.5,y,z-.5);
    const l=project(x-.5,y,z+.5), p=project(x+.5,y,z+.5);
    const down=([x,y])=>[x,y+20];
    if (b.left) face([l,p,down(p),down(l)],b.left);
    if (b.right) face([p,r,down(r),down(p)],b.right);
    if (b.top) face([a,r,p,l],b.top);
    if (b.kind==='water' && noise(x,z)>.5) {
      const [u,v]=project(x,y,z);
      ctx.fillStyle='#a4eced';
      ctx.fillRect(u-5+Math.round(Math.sin(t*.002+x)*3),v,8,2);
    }
    if (b.kind==='lamp') {
      const [u,v]=project(x,y,z);
      ctx.fillStyle='#ffe7a7';
      ctx.fillRect(u-3,v-5,6,6);
      const phase=(t/1500+x*.3)%1;
      ctx.fillStyle='#f4bb7e';
      ctx.fillRect(u+Math.floor(phase*3)*3,v-14-Math.floor(phase*8)*4,4,4);
    }
  }
}
function animate(t) {
  if (!reduced.matches && t-last>40) { render(t); last=t; }
  if (!reduced.matches) requestAnimationFrame(animate);
}
canvas.addEventListener('pointermove', e => {
  if (!reduced.matches) target = (e.offsetX/canvas.clientWidth-.5)*.47;
});
canvas.addEventListener('pointerleave', () => { target=0; });
reduced.addEventListener('change', () => {
  if (reduced.matches) { target=angle=0; render(0); }
  else requestAnimationFrame(animate);
});
render(0);
if (!reduced.matches) requestAnimationFrame(animate);
