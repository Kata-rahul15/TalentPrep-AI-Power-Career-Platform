import { ShieldAlert, ArrowLeft } from 'lucide-react'
import { useNavigate } from 'react-router-dom'
import { useAuth } from '@/core/auth/authService'

export default function AdminAccessDeniedPage() {
  const navigate = useNavigate()
  const { user } = useAuth()

  return (
    <div className="min-h-screen w-full bg-[#FAF8F3] dark:bg-[#080908] flex items-center justify-center p-6">
      <div className="w-full max-w-md rounded-2xl border border-[#E5E0D5] dark:border-[#232621] bg-[#FFFFFF] dark:bg-[#121311] p-8 text-center space-y-5 shadow-sm">
        <div className="w-12 h-12 rounded-xl bg-rose-500/12 text-rose-600 dark:text-rose-400 mx-auto flex items-center justify-center">
          <ShieldAlert className="w-6 h-6" />
        </div>
        <div className="space-y-2">
          <p className="font-mono text-xs font-bold uppercase tracking-wider text-rose-600 dark:text-rose-400">
            403 Forbidden
          </p>
          <h1 className="font-heading font-black text-2xl text-[#080908] dark:text-[#FAF8F3]">
            Administrator Access Required
          </h1>
          <p className="text-xs text-[#383B36] dark:text-[#BDB9AF] leading-relaxed">
            Your account ({user?.email || 'authenticated user'}) does not have{' '}
            <span className="font-mono font-bold">ROLE_ADMIN</span> privileges required to view the
            TalentPrep Admin Console.
          </p>
        </div>
        <button
          type="button"
          onClick={() => navigate('/home', { replace: true })}
          className="inline-flex items-center justify-center gap-2 px-5 py-2.5 rounded-xl bg-[#CDF22B] hover:bg-[#BCE01E] text-[#080908] text-xs font-bold cursor-pointer transition-colors"
        >
          <ArrowLeft className="w-4 h-4" />
          Return to TalentPrep Workspace
        </button>
      </div>
    </div>
  )
}
