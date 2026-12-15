param(
  [Parameter(Mandatory=$true)][string]$ProjectId,
  [string]$ServiceName = "sapnas-kitchen-ai",
  [string]$Region = "us-central1"
)

# Deploys backend to Google Cloud Run strictly capped to Always Free Tier 1 settings.
# Secrets must be set in Cloud Run Environment Variables / Secret Manager, never committed here.
gcloud config set project $ProjectId
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

gcloud services enable run.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

gcloud run deploy $ServiceName `
  --source "$PSScriptRoot" `
  --region $Region `
  --platform managed `
  --allow-unauthenticated `
  --port 8080 `
  --cpu 1 `
  --memory 512Mi `
  --min-instances 0 `
  --max-instances 1 `
  --concurrency 80 `
  --timeout 60 `
  --set-env-vars "NODE_ENV=production,PG_POOL_MAX=5,DRY_RUN=true,BUSINESS_NAME=Sapna's Kitchen,BUSINESS_WHATSAPP_NUMBER=+918866021829,CHEF_WHATSAPP_NUMBER=+917490070723"
