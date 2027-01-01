"use client";

import { useEffect, useRef } from "react";

/**
 * A slow colour glow: a few soft pools of brass, terracotta and verdigris
 * light that drift across the section and lean a little toward the mouse.
 * Only filled, blurred colour: no lines, grids or contours.
 *
 * It only animates while it can be seen: off-screen or in a hidden tab the
 * frame loop stops, and it starts again when the canvas is back in view.
 * With reduced motion it draws one still frame.
 */
export function LivingCanvas({
  tone = "dark",
  className = "",
}: {
  tone?: "dark" | "light";
  className?: string;
}) {
  const canvasRef = useRef<HTMLCanvasElement>(null);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext("2d");
    if (!ctx) return;

    const reduced =
      typeof window !== "undefined" &&
      typeof window.matchMedia === "function" &&
      window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    let raf = 0;
    let width = 0;
    let height = 0;
    let time = 0;
    const pointer = { x: 0.5, y: 0.45, tx: 0.5, ty: 0.45, active: false };

    function resize() {
      if (!canvas || !ctx) return;
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      const rect = canvas.getBoundingClientRect();
      width = rect.width;
      height = rect.height;
      canvas.width = Math.max(1, Math.floor(width * dpr));
      canvas.height = Math.max(1, Math.floor(height * dpr));
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    }

    function onMove(e: PointerEvent) {
      if (!canvas || e.pointerType !== "mouse") return;
      const rect = canvas.getBoundingClientRect();
      pointer.tx = (e.clientX - rect.left) / Math.max(1, rect.width);
      pointer.ty = (e.clientY - rect.top) / Math.max(1, rect.height);
      pointer.active = true;
    }

    function onLeave() {
      pointer.active = false;
      pointer.tx = 0.5;
      pointer.ty = 0.45;
    }

    // Each pool: colour (r, g, b), peak alpha, radius as a share of the
    // canvas's longer side, resting place (x, y) and how far and fast it wanders.
    const pools =
      tone === "dark"
        ? [
            { rgb: "197, 154, 61", a: 0.2, r: 0.46, x: 0.16, y: 0.24, dx: 0.1, dy: 0.08, speed: 0.7 },
            { rgb: "224, 99, 65", a: 0.17, r: 0.42, x: 0.84, y: 0.72, dx: 0.09, dy: 0.1, speed: 0.55 },
            { rgb: "92, 181, 144", a: 0.07, r: 0.34, x: 0.56, y: 0.12, dx: 0.12, dy: 0.06, speed: 0.45 },
          ]
        : [
            { rgb: "200, 75, 42", a: 0.11, r: 0.44, x: 0.86, y: 0.18, dx: 0.08, dy: 0.08, speed: 0.6 },
            { rgb: "197, 154, 61", a: 0.15, r: 0.46, x: 0.12, y: 0.8, dx: 0.1, dy: 0.07, speed: 0.5 },
            { rgb: "46, 111, 86", a: 0.06, r: 0.32, x: 0.5, y: 0.5, dx: 0.14, dy: 0.1, speed: 0.4 },
          ];

    function draw() {
      if (!ctx) return;
      ctx.clearRect(0, 0, width, height);

      pointer.x += (pointer.tx - pointer.x) * 0.04;
      pointer.y += (pointer.ty - pointer.y) * 0.04;
      const lean = pointer.active ? 0.12 : 0.04;
      const side = Math.max(width, height);

      pools.forEach((pool, i) => {
        const phase = time * pool.speed + i * 2.1;
        const cx = (pool.x + Math.sin(phase) * pool.dx + (pointer.x - 0.5) * lean) * width;
        const cy = (pool.y + Math.cos(phase * 0.8) * pool.dy + (pointer.y - 0.5) * lean) * height;
        const radius = Math.max(1, pool.r * side * (1 + Math.sin(phase * 0.6) * 0.06));

        const glow = ctx.createRadialGradient(cx, cy, 0, cx, cy, radius);
        glow.addColorStop(0, `rgba(${pool.rgb}, ${pool.a})`);
        glow.addColorStop(0.55, `rgba(${pool.rgb}, ${pool.a * 0.38})`);
        glow.addColorStop(1, `rgba(${pool.rgb}, 0)`);
        ctx.fillStyle = glow;
        ctx.fillRect(0, 0, width, height);
      });

      raf = 0;
      if (shouldRun()) {
        time += 0.004;
        raf = requestAnimationFrame(draw);
      }
    }

    // Seen unless an observer says otherwise; without IntersectionObserver, always.
    let onScreen = typeof IntersectionObserver === "undefined";
    const shouldRun = () => !reduced && onScreen && document.visibilityState !== "hidden";

    function update() {
      if (shouldRun()) {
        if (!raf) raf = requestAnimationFrame(draw);
      } else if (raf) {
        cancelAnimationFrame(raf);
        raf = 0;
      }
    }

    function onResize() {
      resize();
      // A stopped canvas is redrawn at its new size rather than left blank.
      if (!raf) draw();
    }

    resize();
    draw();

    const observer =
      typeof IntersectionObserver === "undefined"
        ? null
        : new IntersectionObserver((entries) => {
            onScreen = entries[entries.length - 1].isIntersecting;
            update();
          });
    observer?.observe(canvas);

    const parent = canvas.parentElement;
    window.addEventListener("resize", onResize);
    document.addEventListener("visibilitychange", update);
    parent?.addEventListener("pointermove", onMove);
    parent?.addEventListener("pointerleave", onLeave);

    return () => {
      cancelAnimationFrame(raf);
      raf = 0;
      observer?.disconnect();
      window.removeEventListener("resize", onResize);
      document.removeEventListener("visibilitychange", update);
      parent?.removeEventListener("pointermove", onMove);
      parent?.removeEventListener("pointerleave", onLeave);
    };
  }, [tone]);

  return (
    <canvas
      ref={canvasRef}
      aria-hidden="true"
      className={`pointer-events-none absolute inset-0 h-full w-full ${className}`.trim()}
    />
  );
}
