#!/usr/bin/env bash
set -euo pipefail

BUCKET_NAME="category-seo-sitemaps-local"
AWS_REGION="eu-central-1"

if awslocal s3api head-bucket --bucket "${BUCKET_NAME}" >/dev/null 2>&1; then
  echo "S3 bucket '${BUCKET_NAME}' already exists."
else
  awslocal s3 mb "s3://${BUCKET_NAME}" --region "${AWS_REGION}"
  echo "Created S3 bucket '${BUCKET_NAME}' in region '${AWS_REGION}'."
fi
