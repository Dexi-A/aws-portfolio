#!/bin/bash
set -euo pipefail

# 予約管理アプリ用のEC2起動処理。配布先、設定名、IAM権限を環境に合わせる。
# User DataにはトークンやDB認証情報の実値を含めない。
AWS_REGION="ap-northeast-1"
S3_URI="s3://YOUR-BUCKET/reservation-app.tar.gz"
SSM_DB_BASE="/your-prefix/reservation-system/db"
APP_SECRET_ID="your-prefix/reservation-system/db/app-credentials"

if [[ "$S3_URI" == s3://YOUR-BUCKET/* || "$SSM_DB_BASE" == /your-prefix/* || "$APP_SECRET_ID" == your-prefix/* ]]; then
  echo "Set S3_URI, SSM_DB_BASE and APP_SECRET_ID for your AWS environment." >&2
  exit 1
fi

# Private SubnetのEC2は所定の外向き経路からdnf、S3、SSM、Secrets Manager、PyPIにアクセス。
# JSONの構文検証にも使うため、まずPythonを導入する。
dnf install -y python3.11 python3.11-pip tar gzip

# ASGで置換された新EC2でも起動ログを残す。
# 監視基盤に問題があっても予約アプリの起動は止めない。
setup_reservation_cloudwatch_agent() {
  local config_path="/opt/aws/amazon-cloudwatch-agent/etc/cloudwatch-agent.json"

  dnf install -y amazon-cloudwatch-agent || return 1

  # 初期ログに認証情報を埋め込まない。ログ送信先は作成済みのLog Groupに限定。
  # 既存のCloudWatch Logs保持期間7日はコンソール管理し、ここでは指定しない。
  cat > "$config_path" <<'CWAGENT_JSON' || return 1
{
  "agent": {
    "region": "ap-northeast-1"
  },
  "logs": {
    "logs_collected": {
      "files": {
        "collect_list": [
          {
            "file_path": "/var/log/cloud-init.log",
            "log_group_name": "reservation-ec2-startup",
            "log_stream_name": "{instance_id}/cloud-init"
          },
          {
            "file_path": "/var/log/cloud-init-output.log",
            "log_group_name": "reservation-ec2-startup",
            "log_stream_name": "{instance_id}/cloud-init-output"
          }
        ]
      },
      "journald": {
        "collect_list": [
          {
            "log_group_name": "reservation-ec2-startup",
            "log_stream_name": "{instance_id}/reservation-app-service",
            "units": ["reservation-app.service"]
          }
        ]
      }
    }
  }
}
CWAGENT_JSON
  chmod 0600 "$config_path" || return 1
  python3.11 -m json.tool "$config_path" > /dev/null || return 1
  /opt/aws/amazon-cloudwatch-agent/bin/amazon-cloudwatch-agent-ctl \
    -a fetch-config -m ec2 -s -c "file:$config_path" || return 1
}

command -v aws >/dev/null 2>&1 || dnf install -y awscli-2

# 接続先とDB名は非機密のString。EC2のIAMはこの2つのGetParameterだけを許可する。
get_db_parameter() {
  local key="$1"
  aws ssm get-parameter \
    --name "${SSM_DB_BASE}/${key}" \
    --query 'Parameter.Value' \
    --output text \
    --region "$AWS_REGION"
}
DB_HOST="$(get_db_parameter host)"
DB_NAME="$(get_db_parameter name)"
if [[ -z "$DB_HOST" || -z "$DB_NAME" || "$DB_HOST" == "None" || "$DB_NAME" == "None" ]]; then
  echo "Missing SSM DB host or name; stop bootstrap." >&2
  exit 1
fi

# アプリ専用のDBユーザー名とパスワードを、Secrets Managerの1シークレットから取得。
# 管理者（RDSマスター）シークレットへのアクセス権はEC2に付与しない。
APP_SECRET_JSON="$(aws secretsmanager get-secret-value \
  --secret-id "$APP_SECRET_ID" \
  --query 'SecretString' \
  --output text \
  --region "$AWS_REGION")"
if [[ -z "$APP_SECRET_JSON" || "$APP_SECRET_JSON" == "None" ]]; then
  echo "Missing application credentials in Secrets Manager." >&2
  exit 1
fi

# 認証情報は標準出力に出さずrootのみ読み取れる環境ファイルへ出力。
# systemd EnvironmentFile用の引用符・バックスラッシュをエスケープする。
umask 077
DB_HOST="$DB_HOST" DB_NAME="$DB_NAME" python3.11 -c '
import json, os, sys
data = json.load(sys.stdin)
username = data.get("username")
password = data.get("password")
if not isinstance(username, str) or not isinstance(password, str) or not username or not password:
    raise ValueError("Invalid application credential fields")
if any(c in username + password for c in "\n\r\0"):
    raise ValueError("Newline or NUL in credential value")
def quoted(value):
    return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
values = {
    "DB_HOST": os.environ["DB_HOST"],
    "DB_PORT": "5432",
    "DB_NAME": os.environ["DB_NAME"],
    "DB_USER": username,
    "DB_PASSWORD": password,
}
with open("/etc/reservation-app.env", "w", encoding="utf-8") as f:
    for key, value in values.items():
        f.write(key + "=" + quoted(value) + "\n")
' <<< "$APP_SECRET_JSON"
chmod 0600 /etc/reservation-app.env
unset APP_SECRET_JSON

install -d -o ec2-user -g ec2-user -m 0755 /opt/reservation-app
aws s3 cp "$S3_URI" /tmp/reservation-app.tar.gz --region "$AWS_REGION"
tar -xzf /tmp/reservation-app.tar.gz -C /opt/reservation-app
rm -f /tmp/reservation-app.tar.gz

python3.11 -m venv /opt/reservation-app/.venv
/opt/reservation-app/.venv/bin/python -m pip install \
  --no-cache-dir --disable-pip-version-check \
  -r /opt/reservation-app/requirements.txt
chown -R ec2-user:ec2-user /opt/reservation-app

cat > /etc/systemd/system/reservation-app.service <<'UNIT'
[Unit]
Description=Reservation Flask/Gunicorn
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=ec2-user
Group=ec2-user
WorkingDirectory=/opt/reservation-app
EnvironmentFile=/etc/reservation-app.env
ExecStart=/opt/reservation-app/.venv/bin/gunicorn --workers 2 --bind 0.0.0.0:8000 app:app
Restart=on-failure
RestartSec=5

[Install]
WantedBy=multi-user.target
UNIT

systemctl daemon-reload
systemctl enable --now reservation-app.service
echo "Reservation app bootstrap completed; verify /health and /ready."

# 予約アプリの起動を優先し、監視Agentは後から導入する。
if setup_reservation_cloudwatch_agent; then
  echo "CloudWatch Agent bootstrap configured."
else
  echo "WARNING: CloudWatch Agent setup failed; reservation app bootstrap already completed." >&2
fi
