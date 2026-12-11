-- Platform settings table and baseline seed data for plans & model pricing

CREATE TABLE IF NOT EXISTS platform_settings (
    setting_key VARCHAR(100) PRIMARY KEY,
    setting_value TEXT NOT NULL,
    description TEXT,
    updated_by_admin_id UUID,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO plans (id, plan_code, name, description, amount_minor, currency, billing_interval, duration_days, feature_limits, active)
SELECT '11111111-1111-1111-1111-111111111101', 'FREE', 'Free', 'Starter access for resume evaluation and mock interviews', 0, 'INR', 'MONTHLY', 30,
       '{"resumeUploadsPerMonth":3,"interviewSessionsPerMonth":3,"aiAgentMessagesPerMonth":30,"jobMatchesPerMonth":10,"premiumResumeFeatures":false,"premiumInterviewFeatures":false,"aiAllowanceLabel":"Standard"}', TRUE
WHERE NOT EXISTS (SELECT 1 FROM plans WHERE plan_code = 'FREE');

INSERT INTO plans (id, plan_code, name, description, amount_minor, currency, billing_interval, duration_days, feature_limits, active)
SELECT '11111111-1111-1111-1111-111111111102', 'PRO', 'Pro', 'Expanded resume uploads, AI interviews, and premium career intelligence', 49900, 'INR', 'MONTHLY', 30,
       '{"resumeUploadsPerMonth":10,"interviewSessionsPerMonth":10,"aiAgentMessagesPerMonth":200,"jobMatchesPerMonth":50,"premiumResumeFeatures":true,"premiumInterviewFeatures":true,"aiAllowanceLabel":"Expanded"}', TRUE
WHERE NOT EXISTS (SELECT 1 FROM plans WHERE plan_code = 'PRO');

INSERT INTO plans (id, plan_code, name, description, amount_minor, currency, billing_interval, duration_days, feature_limits, active)
SELECT '11111111-1111-1111-1111-111111111103', 'PRO_PLUS', 'Pro Plus', 'High-volume career preparation, priority AI coaching, and maximum interview quota', 99900, 'INR', 'MONTHLY', 30,
       '{"resumeUploadsPerMonth":50,"interviewSessionsPerMonth":50,"aiAgentMessagesPerMonth":1000,"jobMatchesPerMonth":200,"premiumResumeFeatures":true,"premiumInterviewFeatures":true,"aiAllowanceLabel":"Maximum"}', TRUE
WHERE NOT EXISTS (SELECT 1 FROM plans WHERE plan_code = 'PRO_PLUS');

INSERT INTO model_pricing (id, provider, model, pricing_version, input_rate_per_million, output_rate_per_million, cached_input_rate_per_million, currency, effective_from, effective_to, active)
SELECT '22222222-2222-2222-2222-222222222201', 'GROQ', 'qwen/qwen3.8-27b', 'v1-2026-12', 0.20000000, 0.60000000, 0.00000000, 'USD', TIMESTAMP WITH TIME ZONE '2026-01-01 00:00:00+00', NULL, TRUE
WHERE NOT EXISTS (SELECT 1 FROM model_pricing WHERE provider = 'GROQ' AND model = 'qwen/qwen3.8-27b' AND pricing_version = 'v1-2026-12');

INSERT INTO model_pricing (id, provider, model, pricing_version, input_rate_per_million, output_rate_per_million, cached_input_rate_per_million, currency, effective_from, effective_to, active)
SELECT '22222222-2222-2222-2222-222222222202', 'GROQ', 'openai/gpt-oss-120b', 'v1-2026-12', 0.15000000, 0.60000000, 0.00000000, 'USD', TIMESTAMP WITH TIME ZONE '2026-01-01 00:00:00+00', NULL, TRUE
WHERE NOT EXISTS (SELECT 1 FROM model_pricing WHERE provider = 'GROQ' AND model = 'openai/gpt-oss-120b' AND pricing_version = 'v1-2026-12');

INSERT INTO model_pricing (id, provider, model, pricing_version, input_rate_per_million, output_rate_per_million, cached_input_rate_per_million, currency, effective_from, effective_to, active)
SELECT '22222222-2222-2222-2222-222222222203', 'GOOGLE', 'gemini-embedding-001', 'v1-2026-12', 0.02500000, 0.00000000, 0.00000000, 'USD', TIMESTAMP WITH TIME ZONE '2026-01-01 00:00:00+00', NULL, TRUE
WHERE NOT EXISTS (SELECT 1 FROM model_pricing WHERE provider = 'GOOGLE' AND model = 'gemini-embedding-001' AND pricing_version = 'v1-2026-12');
