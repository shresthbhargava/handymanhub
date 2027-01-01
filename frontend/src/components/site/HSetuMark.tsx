export function HSetuMark({ className = "size-8" }: { className?: string }) {
  return (
    <svg
      viewBox="0 0 36 36"
      fill="none"
      aria-hidden="true"
      className={className}
    >
      {/* Left heavy structural beam (worker) */}
      <path d="M5 6h7.5v24H5V6Z" fill="#e2c275" />
      {/* Right heavy structural beam (customer) */}
      <path d="M23.5 6H31v24h-7.5V6Z" fill="#c59a3d" />
      {/* Interlocking bridge span joining both sides into a sharp H-Setu mark */}
      <path d="M12.5 14.5h11v7h-11v-7Z" fill="#e06341" />
      <path d="M15.8 14.5h4.4l-2.2 7h-4.4l2.2-7Z" fill="#0e0e0d" fillOpacity="0.22" />
    </svg>
  );
}
