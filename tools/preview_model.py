"""Write a standalone 3D preview page for the Sentinel model (opens in any browser).

    python tools/preview_model.py [out.html]

Embeds geo/sentinel.geo.json and both textures, and shows three poses side by side:
all ten legs planted (with the same foothold search as the game) on flat ground, a one-block drop,
a one-block step up and a slope. The page title lists how far each foot ended from its foothold.
The poses use the same bone conventions GeckoLib uses at runtime (X mirrored, rotations Z then Y then X),
so what you see here is what SentinelModel produces in game.
"""
import base64
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
A = ROOT / "src/main/resources/assets/matrixsentinels"


def data_uri(p):
    return "data:image/png;base64," + base64.b64encode(p.read_bytes()).decode()


def main():
    out = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/sentinel_preview.html"
    out.parent.mkdir(parents=True, exist_ok=True)
    geo = (A / "geo/sentinel.geo.json").read_text(encoding="utf-8")
    page = TEMPLATE.replace("__GEO__", geo) \
        .replace("__TEX__", data_uri(A / "textures/entity/sentinel.png")) \
        .replace("__GLOW__", data_uri(A / "textures/entity/sentinel_glowmask.png"))
    out.write_text(page, encoding="utf-8")
    print(f"[preview] wrote {out}")


TEMPLATE = r"""<!doctype html>
<html><head><meta charset="utf-8"><title>Sentinel preview</title>
<style>html,body{margin:0;background:#111;color:#bbb;font:13px system-ui}#row{display:flex}canvas{display:block}
.lab{position:absolute;top:8px;font-weight:600}</style></head>
<body><div id="row"></div>
<script src="https://cdnjs.cloudflare.com/ajax/libs/three.js/r128/three.min.js"></script>
<script>
const GEO = __GEO__;
const T = 128;
const loader = new THREE.TextureLoader();
function tex(src){ const t = loader.load(src, () => window.__loaded = (window.__loaded||0)+1); t.magFilter = THREE.NearestFilter; t.minFilter = THREE.NearestFilter; return t; }
const diffuse = tex("__TEX__"), glow = tex("__GLOW__");
const mat = new THREE.MeshStandardMaterial({ map: diffuse, emissiveMap: glow, emissive: 0xffffff, emissiveIntensity: 1.0, roughness: 0.65, metalness: 0.35, transparent: true, alphaTest: 0.1 });

function boxUV(geom, u, v, w, h, d) {
  const r = { east:[u, v+d, d, h], west:[u+d+w, v+d, d, h], up:[u+d, v, w, d], down:[u+d+w, v, w, d], south:[u+2*d+w, v+d, w, h], north:[u+d, v+d, w, h] };
  const order = ["east","west","up","down","south","north"]; // BoxGeometry: px nx py ny pz nz
  const uv = geom.attributes.uv;
  order.forEach((f, i) => { const [x,y,fw,fh] = r[f]; const u0=x/T,u1=(x+fw)/T,vt=1-y/T,vb=1-(y+fh)/T;
    [[u0,vt],[u1,vt],[u0,vb],[u1,vb]].forEach((p, k) => uv.setXY(i*4+k, p[0], p[1])); });
  uv.needsUpdate = true;
}

function build() {
  const bones = {}, root = new THREE.Group();
  const deg = Math.PI / 180;
  for (const b of GEO["minecraft:geometry"][0].bones) {
    const g = new THREE.Group(); g.rotation.order = "ZYX";
    const piv = [-b.pivot[0], b.pivot[1], b.pivot[2]];          // GeckoLib mirrors X
    const parent = b.parent ? bones[b.parent] : null;
    const pp = parent ? parent.userData.pivot : [0,0,0];
    g.position.set(piv[0]-pp[0], piv[1]-pp[1], piv[2]-pp[2]);
    g.userData.pivot = piv;
    if (b.rotation) g.rotation.set(-b.rotation[0]*deg, -b.rotation[1]*deg, b.rotation[2]*deg);
    for (const c of b.cubes || []) {
      const [w,h,d] = c.size, inf = c.inflate || 0;
      const geom = new THREE.BoxGeometry(w + 2*inf, h + 2*inf, d + 2*inf);
      boxUV(geom, c.uv[0], c.uv[1], Math.ceil(w), Math.ceil(h), Math.ceil(d));
      const mesh = new THREE.Mesh(geom, mat);
      const center = [-(c.origin[0] + w/2), c.origin[1] + h/2, c.origin[2] + d/2];
      if (c.rotation) {
        const holder = new THREE.Group(); holder.rotation.order = "ZYX";
        const cp = [-c.pivot[0], c.pivot[1], c.pivot[2]];
        holder.position.set(cp[0]-piv[0], cp[1]-piv[1], cp[2]-piv[2]);
        holder.rotation.set(-c.rotation[0]*deg, -c.rotation[1]*deg, c.rotation[2]*deg);
        mesh.position.set(center[0]-cp[0], center[1]-cp[1], center[2]-cp[2]);
        holder.add(mesh); g.add(holder);
      } else {
        mesh.position.set(center[0]-piv[0], center[1]-piv[1], center[2]-piv[2]);
        g.add(mesh);
      }
    }
    (parent || root).add(g); bones[b.name] = g;
  }
  return { root, bones };
}

// ── Line-for-line port of SentinelModel.freePose + TentacleIK.solve + SentinelLimbs.findFoothold ──
const HOME = [[15,-8],[18,-1],[15,13],[-15,13],[-18,-1],[-15,-8],[-18,6],[-9,20],[9,20],[18,6]];
const PULLS = [1.0, 0.8, 0.6, 0.4, 0.2, 0.05], PULL_X = 0, PULL_Z = 4;
const N = 7, L = 5, TWO_PI = Math.PI * 2, MAX_REACH = N * L - 0.5;
const HOVER = 0.3 * 16;
const rootX = i => 4 * Math.cos(i * TWO_PI / 10), rootY = i => 12 + 4 * Math.sin(i * TWO_PI / 10);
function freePose(i, time, fly) {
  const ang = i * TWO_PI / 10, side = Math.cos(ang), up = Math.sin(ang);
  const speed = 0.16 + 0.2 * fly, amp = 0.09 + 0.13 * fly, A = [], B = [];
  for (let s = 0; s < N; s++) {
    const ph = time * speed - s * 0.75 + i * 0.9;
    let a = amp * Math.sin(ph), b = amp * 0.8 * Math.cos(ph * 0.9 + i);
    if (s === 0) { const spread = 1 - 0.55 * fly, swim = (0.22 - 0.45 * up) * spread, reach = 0.85; a += reach + (swim - reach) * fly; b += 0.5 * side * spread; }
    else a += 0.12 * (1 - fly);
    A.push(a); B.push(b);
  }
  return [A, B];
}
const qYX = (b, a) => new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(0,1,0), b)
  .multiply(new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(1,0,0), a));
function solve(root, parentRot, target, sA, sB) {
  const j = []; const q = parentRot.clone(); j[0] = root.clone();
  for (let s = 0; s < N; s++) { q.multiply(qYX(sB[s], sA[s])); j[s+1] = j[s].clone().add(new THREE.Vector3(0,0,1).applyQuaternion(q).multiplyScalar(L)); }
  const total = N * L, to = target.clone().sub(root);
  if (to.length() >= total * 0.999) { to.normalize(); for (let s = 1; s <= N; s++) j[s] = to.clone().multiplyScalar(L * s).add(root); }
  else for (let it = 0; it < 8; it++) {
    for (let s = 1; s < N; s++) j[s].y += 1.6 * Math.sin(Math.PI * s / N) / (it + 1);
    j[N] = target.clone();
    for (let s = N - 1; s >= 0; s--) j[s] = j[s+1].clone().add(j[s].clone().sub(j[s+1]).normalize().multiplyScalar(L));
    j[0] = root.clone();
    for (let s = 0; s < N; s++) j[s+1] = j[s].clone().add(j[s+1].clone().sub(j[s]).normalize().multiplyScalar(L));
    if (j[N].distanceTo(target) < 0.05) break;
  }
  const A = [], B = []; q.copy(parentRot);
  for (let s = 0; s < N; s++) {
    const d = j[s+1].clone().sub(j[s]).normalize().applyQuaternion(q.clone().invert());
    const a = -Math.asin(Math.max(-1, Math.min(1, d.y))), b = Math.atan2(d.x, d.z);
    A.push(a); B.push(b); q.multiply(qYX(b, a));
  }
  return [A, B, j[N].distanceTo(target)];
}
// Terrains in model space (px). The entity's feet are at y = 0, hovering HOVER above the floor under the body.
const TERRAINS = {
  flat:   (x, z) => -HOVER,
  dropR:  (x, z) => x > 2 ? -HOVER - 16 : -HOVER,
  stepUp: (x, z) => z < -3 ? -HOVER + 16 : -HOVER,
  slope:  (x, z) => -HOVER - x * 0.5,
};
function findFoothold(i, ground) {
  const root = new THREE.Vector3(rootX(i), rootY(i), 10.5);
  for (const pull of PULLS) {
    const mx = PULL_X + (HOME[i][0] - PULL_X) * pull, mz = PULL_Z + (HOME[i][1] - PULL_Z) * pull;
    const gy = ground(mx, mz), fromY = 1.2 * 16;
    if (gy >= fromY || gy < fromY - 4.0 * 16) continue;          // ray misses / starts inside
    const foot = new THREE.Vector3(mx, gy + 0.32, mz);
    if (root.distanceTo(foot) <= MAX_REACH) return foot;
  }
  return null;
}
window.__report = [];
function pose(bones, time, ground, label) {
  const misses = [];
  for (let i = 0; i < 10; i++) {
    let [A, B] = freePose(i, time, 0);
    const foot = findFoothold(i, ground);
    if (foot) {
      const root = new THREE.Vector3(rootX(i), rootY(i), 10.5);
      const [IA, IB, miss] = solve(root, new THREE.Quaternion(), foot, A, B);
      A = IA; B = IB; misses.push(miss.toFixed(2));
    } else misses.push("FREE");
    for (let s = 0; s < N; s++) { const b = bones[`t${i}_${s}`]; b.rotation.x = A[s]; b.rotation.y = B[s]; }
  }
  window.__report.push(label + ":" + misses.join("/"));
}
function addTerrain(scene, ground) {
  const mat = new THREE.MeshLambertMaterial({ color: 0x3f6b35 });
  for (let x = -40; x < 40; x += 4) for (let z = -40; z < 40; z += 4) {
    const y = ground(x + 2, z + 2);
    const tile = new THREE.Mesh(new THREE.BoxGeometry(4, 1, 4), mat);
    tile.position.set(x + 2, y - 0.5, z + 2); scene.add(tile);
  }
}

function view(width, height, ground, camPos, label) {
  const r = new THREE.WebGLRenderer({ antialias: true, preserveDrawingBuffer: true });
  r.setSize(width, height); r.setClearColor(0x9cc4e8);
  const wrap = document.createElement("div"); wrap.style.position = "relative";
  wrap.appendChild(r.domElement);
  const l = document.createElement("div"); l.className = "lab"; l.style.left = "10px"; l.style.color = "#111"; l.textContent = label; wrap.appendChild(l);
  document.getElementById("row").appendChild(wrap);
  const scene = new THREE.Scene();
  scene.add(new THREE.AmbientLight(0xffffff, 0.6));
  const sun = new THREE.DirectionalLight(0xffffff, 0.9); sun.position.set(30, 60, -40); scene.add(sun);
  addTerrain(scene, ground);
  const m = build(); pose(m.bones, 40, ground, label); scene.add(m.root);
  const cam = new THREE.PerspectiveCamera(34, width / height, 1, 1000);
  cam.position.set(...camPos); cam.lookAt(0, 2, 4);
  const draw = () => r.render(scene, cam);
  draw(); setInterval(draw, 300);
}

const single = location.hash === "#single";
document.getElementById("row").style.flexWrap = "wrap";
if (single) {
  view(window.innerWidth, window.innerHeight, TERRAINS.flat, [-62, 28, -50], "");
} else {
  const W = Math.floor(window.innerWidth / 2), H = Math.floor(window.innerHeight / 2);
  view(W, H, TERRAINS.flat, [-70, 32, -55], "Flat ground");
  view(W, H, TERRAINS.dropR, [70, 26, -50], "One-block drop on the right");
  view(W, H, TERRAINS.stepUp, [-75, 26, -20], "One-block step up in front");
  view(W, H, TERRAINS.slope, [10, 30, -80], "Sideways slope");
}
document.title = window.__report.join(" | ");
</script></body></html>
"""

if __name__ == "__main__":
    main()
