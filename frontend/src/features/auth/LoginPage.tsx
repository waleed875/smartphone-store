import { FormEvent, useState } from 'react'
import { HttpError } from '../../api/client'
import { LogoMark } from '../../components/LogoMark'

export function LoginPage({ onLogin }: { onLogin: (username: string, password: string) => Promise<void> }) {
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')

  async function submit(event: FormEvent) {
    event.preventDefault()
    setError('')
    setLoading(true)
    try {
      await onLogin(username, password)
    } catch (err) {
      setError(err instanceof HttpError ? err.message : 'تعذر الاتصال بالنظام. تأكد من تشغيل الخادم.')
    } finally {
      setLoading(false)
    }
  }

  return (
    <main className="luxe-login min-h-screen bg-slate-50 lg:grid lg:grid-cols-[1.05fr_.95fr]">
      <section className="relative hidden overflow-hidden bg-slate-950 p-12 text-white lg:flex lg:flex-col lg:justify-between">
        <div className="absolute -left-24 top-24 h-80 w-80 rounded-full bg-teal-500/15 blur-3xl" />
        <div className="absolute -bottom-24 right-20 h-96 w-96 rounded-full bg-cyan-400/10 blur-3xl" />
        <div className="relative z-10">
          <div className="inline-flex items-center gap-3 rounded-full border border-white/10 bg-white/5 px-4 py-2 text-sm text-slate-200">
            <span className="h-2 w-2 rounded-full bg-emerald-400" />
            يعمل محليًا حتى بدون إنترنت
          </div>
        </div>
        <div className="relative z-10 max-w-xl">
          <p className="mb-5 text-sm font-bold text-teal-300">نظام المتجر الذكي</p>
          <h1 className="text-5xl font-black leading-tight">كل عمليات متجرك، في مكان واحد.</h1>
          <p className="mt-6 max-w-lg text-lg leading-8 text-slate-300">
            مبيعات، مخزون، IMEI، مشتريات، حسابات وتقارير بواجهة عربية مصممة للعمل اليومي بسرعة ووضوح.
          </p>
        </div>
        <div className="relative z-10 text-sm text-slate-500">Smartphone Store • Local First</div>
      </section>

      <section className="flex min-h-screen items-center justify-center p-6 sm:p-10">
        <div className="w-full max-w-md">
          <LogoMark />
          <div className="mt-12">
            <h2 className="text-3xl font-black tracking-tight text-slate-950">مرحبًا بعودتك</h2>
            <p className="mt-2 text-sm leading-6 text-slate-500">سجل الدخول للوصول إلى لوحة إدارة المتجر.</p>
          </div>

          <form onSubmit={submit} className="mt-8 space-y-5">
            <label className="block">
              <span className="mb-2 block text-sm font-bold text-slate-700">اسم المستخدم</span>
              <input
                autoFocus
                autoComplete="username"
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                className="h-12 w-full rounded-2xl border border-slate-200 bg-white px-4 text-slate-950 outline-none transition focus:border-teal-500 focus:ring-4 focus:ring-teal-500/10"
                placeholder="مثال: admin"
              />
            </label>
            <label className="block">
              <span className="mb-2 block text-sm font-bold text-slate-700">كلمة المرور</span>
              <input
                type="password"
                autoComplete="current-password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                className="h-12 w-full rounded-2xl border border-slate-200 bg-white px-4 text-slate-950 outline-none transition focus:border-teal-500 focus:ring-4 focus:ring-teal-500/10"
                placeholder="أدخل كلمة المرور"
              />
            </label>

            {error && <div className="rounded-2xl border border-red-100 bg-red-50 px-4 py-3 text-sm font-semibold text-red-700">{error}</div>}

            <button
              type="submit"
              disabled={loading || !username || !password}
              className="h-12 w-full rounded-2xl bg-teal-700 font-extrabold text-white shadow-lg shadow-teal-900/10 transition hover:bg-teal-800 disabled:cursor-not-allowed disabled:opacity-50"
            >
              {loading ? 'جارٍ تسجيل الدخول…' : 'تسجيل الدخول'}
            </button>
          </form>

          <div className="mt-8 flex items-center gap-2 text-xs text-slate-400">
            <svg viewBox="0 0 24 24" className="h-4 w-4" fill="none" stroke="currentColor" strokeWidth="1.8"><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10Z"/><path d="m9 12 2 2 4-4"/></svg>
            اتصال محلي محمي — قاعدة البيانات لا تتصل بالإنترنت مباشرة.
          </div>
        </div>
      </section>
    </main>
  )
}
