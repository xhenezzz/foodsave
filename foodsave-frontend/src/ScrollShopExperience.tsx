import { useEffect, useRef, useState } from "react";
import type * as ThreeTypes from "three";
import { ArrowDown, ArrowRight, Hand, LocateFixed, MapPin } from "lucide-react";
import type { City, Listing } from "./types";
import { cityName } from "./utils";
import "./ScrollShopExperience.css";

let THREE: typeof import("three");

type Props = {
  city: City;
  listings: Listing[];
  locating: boolean;
  onLocate: () => void;
  onOpen: (listing: Listing) => void;
};

const clamp = (value: number, min: number, max: number) => Math.min(max, Math.max(min, value));
const smooth = (value: number) => value * value * (3 - 2 * value);
const cameraPath = [
  { p: 0, pos: [0, 2.5, 17], look: [0, 1.8, 8.3] },
  { p: 0.23, pos: [0, 2.15, 9.2], look: [0, 1.6, 1] },
  { p: 0.52, pos: [0, 1.9, 3.2], look: [0, 1.45, -4.8] },
  { p: 0.78, pos: [0, 1.82, -4.4], look: [0, 1.5, -9.1] },
  { p: 1, pos: [0, 1.72, -6.3], look: [0, 1.65, -9.7] }
];

function box(
  parent: ThreeTypes.Object3D,
  size: [number, number, number],
  position: [number, number, number],
  material: ThreeTypes.Material
) {
  const mesh = new THREE.Mesh(new THREE.BoxGeometry(...size), material);
  mesh.position.set(...position);
  mesh.castShadow = true;
  mesh.receiveShadow = true;
  parent.add(mesh);
  return mesh;
}

function roundedBox(
  parent: ThreeTypes.Object3D,
  size: [number, number, number],
  position: [number, number, number],
  material: ThreeTypes.Material,
  radius = 0.1
) {
  const [width, height, depth] = size;
  const r = Math.min(radius, width / 2, height / 2);
  const shape = new THREE.Shape();
  shape.moveTo(-width / 2 + r, -height / 2);
  shape.lineTo(width / 2 - r, -height / 2);
  shape.quadraticCurveTo(width / 2, -height / 2, width / 2, -height / 2 + r);
  shape.lineTo(width / 2, height / 2 - r);
  shape.quadraticCurveTo(width / 2, height / 2, width / 2 - r, height / 2);
  shape.lineTo(-width / 2 + r, height / 2);
  shape.quadraticCurveTo(-width / 2, height / 2, -width / 2, height / 2 - r);
  shape.lineTo(-width / 2, -height / 2 + r);
  shape.quadraticCurveTo(-width / 2, -height / 2, -width / 2 + r, -height / 2);
  const geometry = new THREE.ExtrudeGeometry(shape, {
    depth: depth,
    bevelEnabled: true,
    bevelSegments: 3,
    steps: 1,
    bevelSize: Math.min(r * 0.18, depth * 0.12),
    bevelThickness: Math.min(r * 0.18, depth * 0.12),
    curveSegments: 8
  });
  geometry.translate(0, 0, -depth / 2);
  geometry.computeVertexNormals();
  const mesh = new THREE.Mesh(geometry, material);
  mesh.position.set(...position);
  mesh.castShadow = true;
  mesh.receiveShadow = true;
  parent.add(mesh);
  return mesh;
}

function makeStoreScene() {
  const scene = new THREE.Scene();
  scene.background = new THREE.Color("#e9f2e7");
  scene.fog = new THREE.Fog("#e9f2e7", 25, 55);

  const materials = {
    wall: new THREE.MeshStandardMaterial({ color: "#f6f1e7", roughness: 0.88 }),
    green: new THREE.MeshStandardMaterial({ color: "#27754f", roughness: 0.62 }),
    darkGreen: new THREE.MeshStandardMaterial({ color: "#174d37", roughness: 0.64 }),
    wood: new THREE.MeshStandardMaterial({ color: "#b77d48", roughness: 0.66 }),
    lightWood: new THREE.MeshStandardMaterial({ color: "#e4b978", roughness: 0.59 }),
    floor: new THREE.MeshStandardMaterial({ color: "#d9d4c8", roughness: 0.74 }),
    metal: new THREE.MeshStandardMaterial({ color: "#6d8177", metalness: 0.58, roughness: 0.28 }),
    glass: new THREE.MeshPhysicalMaterial({
      color: "#d4eee5", roughness: 0.1, metalness: 0.04, transparent: true, opacity: 0.24,
      transmission: 0.38, thickness: 0.08, side: THREE.DoubleSide
    }),
    bread: new THREE.MeshStandardMaterial({ color: "#c97a35", roughness: 0.53 }),
    breadTop: new THREE.MeshStandardMaterial({ color: "#f2bc68", roughness: 0.48 }),
    cheese: new THREE.MeshStandardMaterial({ color: "#f5cc58", roughness: 0.58 }),
    lettuce: new THREE.MeshStandardMaterial({ color: "#4b9d51", roughness: 0.72 }),
    tomato: new THREE.MeshStandardMaterial({ color: "#d9503f", roughness: 0.48 }),
    cake: new THREE.MeshStandardMaterial({ color: "#e9c8a9", roughness: 0.52 }),
    icing: new THREE.MeshStandardMaterial({ color: "#fff3df", roughness: 0.34 }),
    chocolate: new THREE.MeshStandardMaterial({ color: "#75452e", roughness: 0.4 }),
    packageA: new THREE.MeshStandardMaterial({ color: "#e9c878", roughness: 0.7 }),
    packageB: new THREE.MeshStandardMaterial({ color: "#82b783", roughness: 0.7 }),
    packageC: new THREE.MeshStandardMaterial({ color: "#df9a79", roughness: 0.7 }),
    leaf: new THREE.MeshStandardMaterial({ color: "#3d8149", roughness: 0.75 })
  };

  scene.add(new THREE.HemisphereLight("#fffdf6", "#9aa58d", 2.3));
  const sun = new THREE.DirectionalLight("#fff4dd", 3.7);
  sun.position.set(-4, 10, 7);
  sun.castShadow = true;
  sun.shadow.mapSize.set(1536, 1536);
  sun.shadow.camera.left = -12;
  sun.shadow.camera.right = 12;
  sun.shadow.camera.top = 12;
  sun.shadow.camera.bottom = -12;
  scene.add(sun);
  for (const [x, z] of [[-4.5, 1], [4.5, 1], [0, -5]] as const) {
    const glow = new THREE.PointLight("#ffe5bd", 24, 10);
    glow.position.set(x, 4.8, z);
    scene.add(glow);
  }

  const floor = new THREE.Mesh(new THREE.PlaneGeometry(16, 27), materials.floor);
  floor.rotation.x = -Math.PI / 2;
  floor.position.set(0, -0.07, -2.1);
  floor.receiveShadow = true;
  scene.add(floor);

  for (let x = -7; x <= 7; x += 2) {
    const line = new THREE.Mesh(
      new THREE.BoxGeometry(0.018, 0.005, 26),
      new THREE.MeshStandardMaterial({ color: "#c5c6b9", roughness: 1 })
    );
    line.position.set(x, -0.035, -2.1);
    scene.add(line);
  }
  for (let z = -14; z <= 9; z += 2) {
    const line = new THREE.Mesh(
      new THREE.BoxGeometry(16, 0.005, 0.018),
      new THREE.MeshStandardMaterial({ color: "#c5c6b9", roughness: 1 })
    );
    line.position.set(0, -0.034, z);
    scene.add(line);
  }

  box(scene, [16, 6, 0.42], [0, 3, -15.5], materials.wall);
  box(scene, [0.42, 6, 25], [-7.8, 3, -2.3], materials.wall);
  box(scene, [0.42, 6, 25], [7.8, 3, -2.3], materials.wall);
  box(scene, [16, 0.28, 0.68], [0, 5.88, 8.92], materials.darkGreen);
  roundedBox(scene, [4.5, 0.48, 0.18], [0, 5.42, 8.62], materials.green, 0.16);
  roundedBox(scene, [1.62, 0.085, 0.03], [0, 5.42, 8.51], materials.icing, 0.04);
  roundedBox(scene, [0.68, 0.055, 0.035], [0, 5.3, 8.51], materials.lightWood, 0.025);

  const doorPivots: ThreeTypes.Group[] = [];
  const frontFrameX = [-7.35, -1.42, 1.42, 7.35];
  for (const x of frontFrameX) {
    box(scene, [0.18, 4.45, 0.3], [x, 2.25, 8.77], materials.green);
    box(scene, [0.055, 4.12, 0.08], [x + (x < 0 ? 0.1 : -0.1), 2.25, 8.58], materials.lightWood);
  }
  for (const side of [-1, 1]) {
    const pane = box(scene, [5.72, 4.14, 0.055], [side * 4.35, 2.35, 8.94], materials.glass);
    pane.castShadow = false;
    box(scene, [5.8, 0.09, 0.16], [side * 4.35, 0.23, 8.83], materials.darkGreen);
    box(scene, [5.8, 0.09, 0.16], [side * 4.35, 4.48, 8.83], materials.darkGreen);
    box(scene, [0.065, 4.05, 0.09], [side * 4.35, 2.35, 8.84], materials.metal);
  }
  box(scene, [2.9, 0.18, 0.24], [0, 4.58, 8.78], materials.metal);
  box(scene, [2.9, 0.1, 0.2], [0, 0.16, 8.78], materials.metal);
  for (const side of [-1, 1]) {
    const panel = new THREE.Group();
    panel.position.set(side * 0.65, 0, 8.65);
    scene.add(panel);
    box(panel, [1.3, 4.15, 0.08], [0, 2.27, 0], materials.metal);
    const glassPane = box(panel, [1.15, 3.95, 0.035], [0, 2.29, 0.055], materials.glass);
    glassPane.castShadow = false;
    box(panel, [0.045, 4.0, 0.07], [side * 0.59, 2.29, 0.075], materials.icing);
    box(panel, [1.18, 0.045, 0.07], [0, 4.27, 0.075], materials.icing);
    box(panel, [1.18, 0.045, 0.07], [0, 0.31, 0.075], materials.icing);
    roundedBox(panel, [0.055, 0.72, 0.06], [side < 0 ? 0.48 : -0.48, 2.25, 0.13], materials.lightWood, 0.025);
    doorPivots.push(panel);
  }
  for (const x of [-6.4, -2.1, 2.1, 6.4]) {
    const pane = box(scene, [0.035, 4.0, 0.045], [x, 2.35, 8.87], materials.glass);
    pane.castShadow = false;
  }
  roundedBox(scene, [2.45, 0.055, 0.03], [0, 5.82, 8.52], materials.lightWood, 0.025);

  for (const side of [-1, 1]) {
    const shelfX = side * 6.35;
    for (let z = 4; z >= -9; z -= 4.3) {
      box(scene, [0.72, 0.2, 3.25], [shelfX, 0.75, z], materials.wood);
      box(scene, [0.72, 0.16, 3.25], [shelfX, 2.1, z], materials.wood);
      box(scene, [0.72, 0.16, 3.25], [shelfX, 3.42, z], materials.wood);
      for (let tier = 0; tier < 3; tier++) {
        for (let item = 0; item < 5; item++) {
          const packageMaterial = [materials.packageA, materials.packageB, materials.packageC][(item + tier) % 3];
          const itemZ = z - 1.1 + item * 0.55;
          const itemY = 1.22 + tier * 1.31;
          const pack = roundedBox(
            scene,
            [0.42, 0.58 + ((item % 2) * 0.08), 0.37],
            [shelfX - side * 0.14, itemY, itemZ],
            packageMaterial,
            0.12
          );
          pack.rotation.y = side * -0.12;
          roundedBox(scene, [0.29, 0.14, 0.025], [shelfX - side * 0.14, itemY - 0.04, itemZ + (side < 0 ? 0.2 : -0.2)], materials.icing, 0.035);
        }
      }
    }
  }

  function makeTable(x: number, z: number) {
    const tabletop = new THREE.Mesh(new THREE.CylinderGeometry(0.95, 1.03, 0.16, 32), materials.lightWood);
    tabletop.position.set(x, 1.05, z);
    tabletop.castShadow = true;
    scene.add(tabletop);
    const stem = new THREE.Mesh(new THREE.CylinderGeometry(0.12, 0.24, 0.98, 12), materials.metal);
    stem.position.set(x, 0.53, z);
    scene.add(stem);
    const base = new THREE.Mesh(new THREE.CylinderGeometry(0.48, 0.48, 0.1, 24), materials.metal);
    base.position.set(x, 0.08, z);
    scene.add(base);
    for (const side of [-1, 1]) {
      const chairX = x + side * 1.45;
      box(scene, [0.72, 0.16, 0.72], [chairX, 0.62, z], materials.green);
      box(scene, [0.72, 0.72, 0.15], [chairX, 1.03, z - 0.3], materials.darkGreen);
      for (const legSide of [-1, 1]) box(scene, [0.08, 0.56, 0.08], [chairX + legSide * 0.25, 0.3, z], materials.metal);
    }
  }
  makeTable(-3.9, 3.1);
  makeTable(3.9, 3.1);
  makeTable(-3.9, -1.3);
  makeTable(3.9, -1.3);

  for (const x of [-4.5, 4.5]) {
    roundedBox(scene, [2.7, 0.12, 0.28], [x, 0.92, -4.45], materials.lightWood, 0.06);
    roundedBox(scene, [2.7, 0.12, 0.28], [x, 1.72, -4.45], materials.lightWood, 0.06);
    for (const shelfY of [1.13, 1.93]) {
      for (let i = 0; i < 4; i++) {
        const material = [materials.packageA, materials.packageB, materials.packageC][i % 3];
        const itemX = x - 0.94 + i * 0.63;
        const jar = new THREE.Mesh(new THREE.CylinderGeometry(0.16, 0.18, 0.42, 24), material);
        jar.position.set(itemX, shelfY + 0.23, -4.45);
        jar.castShadow = true;
        scene.add(jar);
        const cap = new THREE.Mesh(new THREE.CylinderGeometry(0.15, 0.15, 0.065, 24), materials.metal);
        cap.position.set(itemX, shelfY + 0.47, -4.45);
        scene.add(cap);
        const label = roundedBox(scene, [0.2, 0.13, 0.018], [itemX, shelfY + 0.23, -4.264], materials.icing, 0.035);
        label.castShadow = false;
      }
    }
    for (const side of [-1, 1]) roundedBox(scene, [0.13, 2.05, 0.22], [x + side * 1.35, 1.85, -4.45], materials.metal, 0.05);
  }

  const counter = new THREE.Group();
  counter.position.set(0, 0, -9.05);
  scene.add(counter);
  roundedBox(counter, [5.3, 1.25, 1.52], [0, 0.68, 0], materials.darkGreen, 0.18);
  roundedBox(counter, [5.48, 0.12, 1.62], [0, 1.34, 0], materials.lightWood, 0.12);
  roundedBox(counter, [5.12, 1.2, 1.38], [0, 2.05, -0.08], materials.glass, 0.09);
  for (const x of [-2.56, 2.56]) roundedBox(counter, [0.1, 1.25, 1.55], [x, 2, -0.06], materials.metal, 0.035);
  roundedBox(counter, [5.15, 0.09, 1.48], [0, 2.66, -0.06], materials.glass, 0.06);
  roundedBox(counter, [5.14, 0.08, 1.5], [0, 1.38, -0.06], materials.metal, 0.035);
  roundedBox(counter, [5.14, 0.08, 1.5], [0, 2.62, -0.06], materials.metal, 0.035);
  const camera = new THREE.PerspectiveCamera(42, 1, 0.1, 80);
  const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: false, powerPreference: "high-performance" });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.6));
  renderer.setSize(1, 1);
  renderer.outputColorSpace = THREE.SRGBColorSpace;
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.15;
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = THREE.PCFSoftShadowMap;
  renderer.domElement.setAttribute("aria-label", "Интерактивная 3D-сцена магазина FoodSave");
  renderer.domElement.setAttribute("role", "img");

  return { scene, camera, renderer, doorPivots, counter };
}

export function ScrollShopExperience({ city, listings, locating, onLocate, onOpen }: Props) {
  const sectionRef = useRef<HTMLElement>(null);
  const stageRef = useRef<HTMLDivElement>(null);
  const canvasHostRef = useRef<HTMLDivElement>(null);
  const cardsRef = useRef<HTMLDivElement>(null);
  const progressBarRef = useRef<HTMLSpanElement>(null);
  const progressRef = useRef(0);
  const yawRef = useRef(0);
  const pitchRef = useRef(0);
  const pointerRef = useRef({ x: 0, y: 0, active: false, pointerId: -1 });
  const [phase, setPhase] = useState(0);
  const [sceneError, setSceneError] = useState(false);

  useEffect(() => {
    const hostElement = canvasHostRef.current;
    const sectionElement = sectionRef.current;
    const stageElement = stageRef.current;
    const cards = cardsRef.current;
    if (!hostElement || !sectionElement || !stageElement) return;
    const host: HTMLDivElement = hostElement;
    const section: HTMLElement = sectionElement;
    const stage: HTMLDivElement = stageElement;

    let cancelled = false;
    let teardown: (() => void) | undefined;

    void import("three").then(three => {
      if (cancelled) return;
      THREE = three;
      let world: ReturnType<typeof makeStoreScene>;
      try {
        world = makeStoreScene();
        host.appendChild(world.renderer.domElement);
      } catch (error) {
        console.error("Не удалось запустить 3D-сцену магазина:", error);
        setSceneError(true);
        return;
      }

      let scrollFrame = 0;
      let currentPhase = -1;
      let active = true;
      let donutStarted = false;
      let realFoodCount = 0;
      const foodLoaderPromise = import("three/addons/loaders/GLTFLoader.js").then(({ GLTFLoader }) => new GLTFLoader());
      const target = new THREE.Vector3();
      const rawPosition = new THREE.Vector3();
      const offset = new THREE.Vector3();
      const pitchAxis = new THREE.Vector3(1, 0, 0);
      const yawAxis = new THREE.Vector3(0, 1, 0);

      async function loadFoodModel(url: string, x: number, targetSize: number, rotationX = 0) {
        try {
          const loader = await foodLoaderPromise;
          if (!active) return;
          const gltf = await loader.loadAsync(url);
          if (!active) {
            gltf.scene.traverse(object => {
              if (object instanceof THREE.Mesh) {
                object.geometry.dispose();
                const materials = Array.isArray(object.material) ? object.material : [object.material];
                materials.forEach(material => {
                  for (const value of Object.values(material)) {
                    if (value instanceof THREE.Texture) value.dispose();
                  }
                  material.dispose();
                });
              }
            });
            return;
          }

          const model = gltf.scene;
          model.rotation.x = rotationX;
          model.updateMatrixWorld(true);
          const bounds = new THREE.Box3().setFromObject(model);
          const size = bounds.getSize(new THREE.Vector3());
          const longestSide = Math.max(size.x, size.y, size.z);
          if (!Number.isFinite(longestSide) || longestSide <= 0) {
            console.warn(`3D-модель еды имеет пустые размеры: ${url}`);
            return;
          }
          model.scale.setScalar(targetSize / longestSide);
          model.updateMatrixWorld(true);
          bounds.setFromObject(model);
          const center = bounds.getCenter(new THREE.Vector3());
          model.position.add(new THREE.Vector3(x - center.x, 1.5 - bounds.min.y, 0.18 - center.z));
          model.traverse(object => {
            if (object instanceof THREE.Mesh) {
              object.castShadow = true;
              object.receiveShadow = true;
              object.frustumCulled = false;
            }
          });

          const plate = new THREE.Mesh(
            new THREE.CylinderGeometry(0.39, 0.41, 0.045, 40),
            new THREE.MeshStandardMaterial({ color: "#fffaf1", roughness: 0.24 })
          );
          plate.position.set(x, 1.47, 0.18);
          plate.receiveShadow = true;
          world.counter.add(plate);
          world.counter.add(model);
          realFoodCount++;
          render();
        } catch (error) {
          console.warn(`Не удалось загрузить 3D-модель еды «${url}»; оставлена встроенная иллюстрация.`, error);
        }
      }

      function startDonutModel() {
        if (donutStarted) return;
        donutStarted = true;
        void loadFoodModel("/%D0%BF%D0%BE%D0%BD%D1%87.glb", 1.2, 1.05);
      }

      function resize() {
        if (!active) return;
        const width = host.clientWidth;
        const height = host.clientHeight;
        if (!width || !height) return;
        world.camera.aspect = width / height;
        world.camera.fov = width < 680 ? 52 : 42;
        world.camera.updateProjectionMatrix();
        world.renderer.setSize(width, height);
        render();
      }

      function updateProgress() {
        scrollFrame = 0;
        const sectionRect = section.getBoundingClientRect();
        const stageRect = stage.getBoundingClientRect();
        const distance = Math.max(1, sectionRect.height - stageRect.height);
        progressRef.current = clamp((stageRect.top - sectionRect.top) / distance, 0, 1);
        if (progressBarRef.current) progressBarRef.current.style.transform = `scaleX(${progressRef.current})`;
        const nextPhase = progressRef.current < 0.2 ? 0 : progressRef.current < 0.43 ? 1 : progressRef.current < 0.7 ? 2 : 3;
        if (progressRef.current > 0.55) startDonutModel();
        if (nextPhase !== currentPhase) {
          currentPhase = nextPhase;
          setPhase(nextPhase);
        }
        if (cards) {
          const reveal = smooth(clamp((progressRef.current - 0.68) / 0.2, 0, 1));
          cards.style.opacity = String(reveal);
          cards.style.transform = `translate3d(0,${(1 - reveal) * 35}px,0) scale(${0.94 + reveal * 0.06})`;
          cards.style.pointerEvents = reveal > 0.94 ? "auto" : "none";
        }
      }

      function onScroll() {
        if (!scrollFrame) scrollFrame = requestAnimationFrame(() => {
          updateProgress();
          render();
        });
      }

      function render() {
        if (!active) return;
        const progress = progressRef.current;
        let segment = 0;
        while (segment < cameraPath.length - 2 && progress > cameraPath[segment + 1].p) segment++;
        const start = cameraPath[segment];
        const end = cameraPath[segment + 1];
        const amount = smooth(clamp((progress - start.p) / (end.p - start.p), 0, 1));
        rawPosition.set(
          start.pos[0] + (end.pos[0] - start.pos[0]) * amount,
          start.pos[1] + (end.pos[1] - start.pos[1]) * amount,
          start.pos[2] + (end.pos[2] - start.pos[2]) * amount
        );
        target.set(
          start.look[0] + (end.look[0] - start.look[0]) * amount,
          start.look[1] + (end.look[1] - start.look[1]) * amount,
          start.look[2] + (end.look[2] - start.look[2]) * amount
        );
        offset.copy(rawPosition).sub(target);
        offset.applyAxisAngle(pitchAxis, pitchRef.current);
        offset.applyAxisAngle(yawAxis, yawRef.current);
        world.camera.position.copy(target).add(offset);
        world.camera.lookAt(target);

        const doorOpen = smooth(clamp((progress - 0.035) / 0.2, 0, 1));
        world.doorPivots[0].position.x = -0.65 - doorOpen * 0.82;
        world.doorPivots[1].position.x = 0.65 + doorOpen * 0.82;
        world.renderer.render(world.scene, world.camera);
      }

      function pointerDown(event: PointerEvent) {
        pointerRef.current = { x: event.clientX, y: event.clientY, active: true, pointerId: event.pointerId };
        world.renderer.domElement.setPointerCapture(event.pointerId);
        stage.classList.add("is-dragging");
      }
      function pointerMove(event: PointerEvent) {
        const pointer = pointerRef.current;
        if (!pointer.active || pointer.pointerId !== event.pointerId) return;
        const dx = event.clientX - pointer.x;
        const dy = event.clientY - pointer.y;
        pointer.x = event.clientX;
        pointer.y = event.clientY;
        yawRef.current = clamp(yawRef.current + dx * 0.006, -0.72, 0.72);
        if (event.pointerType === "mouse") pitchRef.current = clamp(pitchRef.current + dy * 0.004, -0.25, 0.25);
        render();
      }
      function pointerUp(event: PointerEvent) {
        if (pointerRef.current.pointerId !== event.pointerId) return;
        pointerRef.current.active = false;
        stage.classList.remove("is-dragging");
      }

      const canvas = world.renderer.domElement;
      canvas.addEventListener("pointerdown", pointerDown);
      canvas.addEventListener("pointermove", pointerMove);
      canvas.addEventListener("pointerup", pointerUp);
      canvas.addEventListener("pointercancel", pointerUp);
      window.addEventListener("scroll", onScroll, { passive: true });
      window.addEventListener("resize", resize);
      const observer = new ResizeObserver(resize);
      observer.observe(host);
      resize();
      updateProgress();
      render();
      void Promise.allSettled([
        loadFoodModel("/sandwich_hand-painted.glb", -1.2, 0.88),
        loadFoodModel("/3bab6a8c-7bf2-4f54-b66c-d37a9204e0f2.glb", 0, 0.88)
      ]).then(results => {
        if (!active || realFoodCount) return;
        const failures = results.filter(result => result.status === "rejected");
        if (failures.length) console.error("Не удалось загрузить модели еды в витрину:", failures);
      });

      teardown = () => {
        active = false;
        cancelAnimationFrame(scrollFrame);
        window.removeEventListener("scroll", onScroll);
        window.removeEventListener("resize", resize);
        canvas.removeEventListener("pointerdown", pointerDown);
        canvas.removeEventListener("pointermove", pointerMove);
        canvas.removeEventListener("pointerup", pointerUp);
        canvas.removeEventListener("pointercancel", pointerUp);
        observer.disconnect();
        world.scene.traverse(object => {
          if (object instanceof THREE.Mesh) {
            object.geometry.dispose();
            const materials = Array.isArray(object.material) ? object.material : [object.material];
            materials.forEach(material => {
              for (const value of Object.values(material)) {
                if (value instanceof THREE.Texture) value.dispose();
              }
              material.dispose();
            });
          }
        });
        world.renderer.dispose();
        canvas.remove();
      };
    }).catch(error => {
      if (!cancelled) {
        console.error("Не удалось загрузить 3D-сцену магазина:", error);
        setSceneError(true);
      }
    });

    return () => {
      cancelled = true;
      teardown?.();
    };
  }, []);

  const phaseText = [
    { label: "ПРОЛИСТАЙ, ЧТОБЫ ЗАЙТИ", title: <>Хорошая еда.<br/><em>Не пропадёт.</em></>, description: "Загляни внутрь — здесь свежие продукты ждут, чтобы их успели спасти." },
    { label: "ДВЕРИ УЖЕ ОТКРЫТЫ", title: <>Вкусное<br/><em>рядом.</em></>, description: "Пекарни, кафе и магазины твоего города — теперь в одном месте." },
    { label: "СВЕЖЕЕ СЕГОДНЯ", title: <>Выбирай,<br/><em>что любишь.</em></>, description: "Пройдём мимо столиков прямо к витрине с выпечкой, блюдами и десертами." },
    { label: "ВИТРИНА FOODSave", title: <>Спаси еду.<br/><em>Забери выгоду.</em></>, description: "Прокрути ниже — витрина раскроется в реальные предложения поблизости." }
  ][phase];

  return <section ref={sectionRef} className="scroll-shop-experience" aria-label="Интерактивный магазин FoodSave">
    <div ref={stageRef} className="shop-stage">
      <div ref={canvasHostRef} className={`shop-canvas${sceneError ? " scene-unavailable" : ""}`}>
        {sceneError && <div className="shop-scene-fallback" aria-hidden="true"><span>🥐</span><span>🥪</span><span>🍰</span></div>}
      </div>
      {sceneError && <div className="shop-scene-message" role="status">3D-сцена временно недоступна, но каталог ниже работает.</div>}
      <div className="shop-scene-wash" aria-hidden="true"/>
      <div className="shop-copy">
        <span className="shop-eyebrow"><MapPin size={14}/>{cityName(city)} · FoodSave</span>
        <span className="shop-step">{phaseText.label}</span>
        <h1>{phaseText.title}</h1>
        <p>{phaseText.description}</p>
        <div className="shop-actions">
          <a className="primary-btn" href="#offers">Смотреть предложения <ArrowRight size={17}/></a>
          <button className="ghost-btn" onClick={onLocate} disabled={locating}><LocateFixed size={17}/>{locating ? "Определяем адрес…" : "Рядом со мной"}</button>
        </div>
        <div className="shop-drag-hint"><Hand size={15}/> Перетаскивай сцену, чтобы осмотреться</div>
      </div>
      <div className="shop-stage-footer">
        <span>ИНТЕРАКТИВНАЯ ВИТРИНА · {cityName(city)}</span>
        <span className="shop-scroll-hint"><ArrowDown size={14}/> Прокручивай страницу</span>
      </div>
      <div ref={cardsRef} className="shop-live-offers">
        {listings.length ? <>
          <div className="shop-offers-heading"><span>СЕГОДНЯ В ВИТРИНЕ</span><b>Актуальные предложения рядом</b></div>
          <div className="shop-offers-row">
            {listings.slice(0, 3).map(listing => <button className="shop-offer-card" key={listing.id} onClick={() => onOpen(listing)}>
              <span className="shop-offer-category">{listing.businessName || "FoodSave"}</span>
              <b>{listing.title}</b>
              <span className="shop-offer-price"><strong>{listing.foodSavePrice.toLocaleString("ru-RU")} ₸</strong><del>{listing.originalPrice.toLocaleString("ru-RU")} ₸</del><ArrowRight size={15}/></span>
            </button>)}
          </div>
        </> : <div className="shop-no-offers">Сейчас в витрине нет доступных предложений — загляни в каталог ниже.</div>}
      </div>
      <div className="shop-progress" aria-hidden="true"><span ref={progressBarRef}/></div>
    </div>
  </section>;
}
