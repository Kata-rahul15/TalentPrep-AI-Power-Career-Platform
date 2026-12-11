import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { motion } from 'framer-motion'
import { Upload } from 'lucide-react'
import FileUploader from '../components/FileUploader'
import { useResumeContext } from '../context/ResumeContext'
import { Button } from '../components/ResumeUI'
import { billingApi } from '@/features/billing/services/billingApi'

export default function ResumeUpload() {
  const navigate = useNavigate()
  const [selectedFile, setSelectedFile] = useState<File | null>(null)
  const { startUpload, activeUpload } = useResumeContext()
  const { data: billingOverview } = useQuery({
    queryKey: ['billing', 'overview'],
    queryFn: billingApi.getOverview,
  })
  const resumeQuota = billingOverview?.quotas?.find((q) => q.featureKey === 'RESUME_UPLOAD')
  const isQuotaExhausted = resumeQuota !== undefined && resumeQuota.remaining <= 0

  const isUploadingOrProcessing =
    activeUpload.status === 'uploading' || activeUpload.status === 'processing'

  const handleUpload = async () => {
    if (!selectedFile || isUploadingOrProcessing) return
    try {
      await startUpload(selectedFile)
    } catch {
      // Error handled by modal
    }
  }

  return (
    <div className="max-w-xl mx-auto py-2 space-y-4">
      <motion.div initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} className="flex items-start justify-between gap-3">
        <div>
          <h1 className="font-heading font-black text-lg sm:text-xl text-foreground mb-0.5 leading-tight">
            Upload Resume
          </h1>
          <p className="text-xs text-muted-foreground leading-tight">
            Upload your PDF or DOCX resume. We'll parse, analyze, and evaluate it using AI.
          </p>
        </div>
        {resumeQuota && (
          <div className="px-2.5 py-1.5 rounded-lg border border-border bg-card text-right flex-shrink-0">
            <p className="text-[10px] font-mono uppercase tracking-wider text-muted-foreground">
              {billingOverview?.planCode || 'FREE'} Plan
            </p>
            <p className="text-xs font-mono font-bold text-foreground tabular-nums">
              {resumeQuota.remaining} / {resumeQuota.limit} left
            </p>
          </div>
        )}
      </motion.div>

      <motion.div
        initial={{ opacity: 0, y: 12 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{ delay: 0.05 }}
        className="bg-card border border-border rounded-xl p-4 sm:p-5 space-y-4 shadow-2xs"
      >
        <FileUploader
          onFileSelect={setSelectedFile}
          isUploading={isUploadingOrProcessing}
          uploadProgress={activeUpload.uploadProgress}
        />

        {isQuotaExhausted && (
          <div className="p-2.5 bg-danger/5 border border-danger/20 rounded-lg text-xs text-danger flex items-center justify-between gap-2">
            <span>You have used all {resumeQuota?.limit} resume analyses in your current {billingOverview?.planCode || 'FREE'} plan.</span>
            <button
              type="button"
              onClick={() => navigate('/billing/plans')}
              className="font-semibold underline whitespace-nowrap cursor-pointer"
            >
              Upgrade Plan
            </button>
          </div>
        )}

        {activeUpload.status === 'failed' && activeUpload.error && (
          <div className="p-2.5 bg-danger/5 border border-danger/20 rounded-lg text-xs text-danger flex items-center justify-between gap-2">
            <span>{activeUpload.error}</span>
            {(activeUpload.error.toLowerCase().includes('quota') || activeUpload.error.toLowerCase().includes('upgrade')) && (
              <button
                type="button"
                onClick={() => navigate('/billing/plans')}
                className="font-semibold underline whitespace-nowrap cursor-pointer"
              >
                Upgrade Plan
              </button>
            )}
          </div>
        )}

        <div className="flex items-center gap-2.5 pt-1">
          <Button
            onClick={handleUpload}
            disabled={!selectedFile || isUploadingOrProcessing || isQuotaExhausted}
            loading={isUploadingOrProcessing}
            size="md"
            className="flex-1"
          >
            <Upload className="w-3.5 h-3.5" />
            <span>{isUploadingOrProcessing ? 'Processing Resume...' : 'Upload Resume'}</span>
          </Button>
          <Button
            variant="secondary"
            size="md"
            onClick={() => navigate('/resume')}
            disabled={isUploadingOrProcessing}
          >
            Cancel
          </Button>
        </div>
      </motion.div>

      {/* Tips */}
      <motion.div
        initial={{ opacity: 0 }}
        animate={{ opacity: 1 }}
        transition={{ delay: 0.1 }}
        className="bg-card border border-[#E5E0D5] rounded-xl p-4 sm:p-5 space-y-3"
      >
        <h3 className="font-heading font-bold text-xs uppercase tracking-wider text-[#080908]">
          Tips for a higher ATS score
        </h3>
        <ul className="space-y-2 text-xs text-muted-foreground">
          {[
            'Use a clean single-column layout — multi-column tables fail ATS parsing.',
            'Avoid headers, footers, graphic tables, and text boxes.',
            'Include exact job title keywords matching target job listings.',
            'Use consistent naming: FirstName_LastName_Resume.pdf.',
            'Ensure contact coordinates (email, phone, LinkedIn) are prominent at top.',
          ].map((tip, i) => (
            <li key={i} className="flex items-start gap-2.5">
              <span className="w-4 h-4 rounded-full bg-[#080908] text-[#CDF22B] text-[10px] font-mono font-bold flex items-center justify-center flex-shrink-0 mt-0.5">
                {i + 1}
              </span>
              <span className="text-[12px] leading-relaxed text-foreground">{tip}</span>
            </li>
          ))}
        </ul>
      </motion.div>
    </div>
  )
}
