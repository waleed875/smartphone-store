export function LogoMark({ compact = false }: { compact?: boolean }) {
  return (
    <div className="flex items-center gap-3">
      <div className="grid h-11 w-11 shrink-0 place-items-center rounded-2xl bg-teal-700 text-white shadow-lg shadow-teal-900/10">
        <svg viewBox="0 0 24 24" className="h-6 w-6" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
          <rect x="7" y="2.5" width="10" height="19" rx="2.5" />
          <circle cx="10" cy="6.5" r="1" />
          <circle cx="14" cy="6.5" r="1" />
          <path d="M10 18.5h4" />
        </svg>
      </div>
      {!compact && (
        <div>
          <div className="font-extrabold tracking-tight text-slate-900">متجر الهواتف</div>
          <div className="mt-0.5 text-xs text-slate-500">منظومة الإدارة والمالية</div>
        </div>
      )}
    </div>
  )
}
