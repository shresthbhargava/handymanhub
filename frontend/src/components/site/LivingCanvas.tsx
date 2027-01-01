"use client";

import { useEffect, useRef } from "react";

/**
 * Silky 60fps organic contour ribbon canvas (zero grids).
 * Flowing brushed-brass and burnt-terracotta silk contour waves that gently
 * part around the mouse cursor and respect prefers-reduced-motion.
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

    const lineCount = tone === "dark" ? 10 : 8;

    function draw() {
      if (!ctx) return;
      ctx.clearRect(0, 0, width, height);

      pointer.x += (pointer.tx - pointer.x) * 0.055;
      pointer.y += (pointer.ty - pointer.y) * 0.055;

      const px = pointer.x * width;
      const py = pointer.y * height;

      for (let i = 0; i < lineCount; i++) {
        const progress = i / (lineCount - 1);
        const baseY = height * (0.14 + progress * 0.72);
        const phase = time * (0.28 + progress * 0.14) + i * 0.65;

        ctx.beginPath();
        const segments = 60;
        for (let s = 0; s <= segments; s++) {
          const t = s / segments;
          const x = t * width;
          const wave =
            Math.sin(t * Math.PI * 2.2 + phase) * 24 +
            Math.cos(t * Math.PI * 3.8 - phase * 0.6) * 13 +
            Math.sin(t * Math.PI * 1.1 + i * 0.9) * 18;

          const dx = x - px;
          const dy = baseY + wave - py;
          const dist = Math.hypot(dx, dy);
          const influence = Math.max(0, 1 - dist / 260);
          const pull = influence * influence * (dy >= 0 ? 40 : -40) * (pointer.active ? 1 : 0.3);

          const y = baseY + wave + pull;
          if (s === 0) ctx.moveTo(x, y);
          else ctx.lineTo(x, y);
        }

        const isTerracotta = i % 4 === 2;
        if (tone === "dark") {
          ctx.strokeStyle = isTerracotta
            ? `rgba(224, 99, 65, ${0.13 + progress * 0.07})`
            : `rgba(197, 154, 61, ${0.12 + (1 - Math.abs(progress - 0.5)) * 0.09})`;
        } else {
          ctx.strokeStyle = isTerracotta
            ? `rgba(200, 75, 42, ${0.1 + progress * 0.05})`
            : `rgba(197, 154, 61, ${0.12 + (1 - Math.abs(progress - 0.5)) * 0.07})`;
        }
        ctx.lineWidth = isTerracotta ? 1.05 : 0.85;
        ctx.stroke();
      }

      raf = 0;
      if (shouldRun()) {
        time += 0.011;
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
