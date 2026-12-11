import React from 'react'
import { NavLink } from 'react-router-dom'
import { CreditCard, Sparkles, Activity, History, ShieldCheck } from 'lucide-react'
import { useAuth } from '@/core/auth/authService'
import { cn } from '@/shared/utils/utils'

interface BillingLayoutProps {
  title: string
  subtitle: string
  children: React.ReactNode
}

export default function BillingLayout({ title, subtitle, children }: BillingLayoutProps) {
  const { user } = useAuth()
  const isAdmin = Boolean(user?.role?.toUpperCase().includes('ADMIN'))

  const tabs = [
    { to: '/billing', label: 'Overview', icon: CreditCard, end: true },
    { to: '/billing/plans', label: 'Plans & Pricing', icon: Sparkles, end: false },
    { to: '/billing/usage', label: 'Usage & Quotas', icon: Activity, end: false },
    { to: '/billing/history', label: 'Payment History', icon: History, end: false },
    ...(isAdmin ? [{ to: '/admin/billing', label: 'Admin Console', icon: ShieldCheck, end: false }] : []),
  ]

  return (
    <div className="flex-1 w-full min-w-0 px-4 sm:px-6 lg:px-8 py-8 space-y-6 max-w-7xl mx-auto">
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4 pb-5 border-b border-[#E5E0D5] dark:border-[#232621]">
        <div>
          <h1 className="font-heading font-black text-2xl sm:text-3xl text-[#080908] dark:text-[#FAF8F3] tracking-tight">
            {title}
          </h1>
          <p className="text-sm text-[#383B36] dark:text-[#BDB9AF] mt-1">{subtitle}</p>
        </div>
      </div>

      <nav className="flex flex-wrap gap-2 border-b border-[#E5E0D5] dark:border-[#232621] pb-3" aria-label="Billing Navigation">
        {tabs.map((tab) => (
          <NavLink
            key={tab.to}
            to={tab.to}
            end={tab.end}
            className={({ isActive }) =>
              cn(
                'inline-flex items-center gap-2 px-3.5 py-2 rounded-lg text-xs font-semibold transition-colors',
                isActive
                  ? 'bg-[#080908] text-[#CDF22B] dark:bg-[#CDF22B] dark:text-[#080908]'
                  : 'text-[#383B36] dark:text-[#D8D5CB] bg-[#FFFFFF] dark:bg-[#121311] border border-[#E5E0D5] dark:border-[#232621] hover:border-[#080908]/30'
              )
            }
          >
            <tab.icon className="w-3.5 h-3.5" />
            {tab.label}
          </NavLink>
        ))}
      </nav>

      {children}
    </div>
  )
}
