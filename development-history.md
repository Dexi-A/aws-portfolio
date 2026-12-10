# 開発・学習履歴

2026年11月18日から、AWS認定ソリューションアーキテクト アソシエイトの学習で得た知識を実践につなげるため、個人開発とハンズオンに取り組んできました。

サーバーレス構成からEC2を使用した3層構成、要件に基づくアーキテクチャ設計、コンテナベースの構成へと学習対象を広げています。

## 開発・学習の経過

| 時期（2026年） | 実施内容 |
| --- | --- |
| 11月17日 | AWS認定ソリューションアーキテクト アソシエイトを取得 |
| 11月18〜20日 | サーバーレス タスク管理アプリを設計・構築。CloudFront、S3、Cognito、API Gateway、Lambda、DynamoDBの連携、認証・認可、CRUD、ユーザー別一覧の分離を検証。CORSと認可スコープの障害調査・対応を実施 |
| 11月20〜23日 | 会議室予約管理アプリを設計・構築。VPCによるネットワーク分離、ALBによる負荷分散、EC2 Auto Scaling、RDS Multi-AZ、監視・通知を学習。EC2の自動置換による障害復旧とUser Dataの改善を実施 |
| 11月23〜27日 | レシピWebアプリ アーキテクチャ設計（通常版・設計編）に取り組む。要件定義、データベース・API設計、複数のAWS構成案の比較、セキュリティ・可用性・運用・障害試験計画・コスト試算を実施 |
| 11月26〜28日 | 構築・検証経験を優先する方針へ転換し、コンテナベース レシピWebアプリ（簡易版）を開始。アプリケーションの開発、ローカル環境の確認、Dockerの基本学習を実施 |
| 11月30日〜12月5日 | 簡易版のDockerfile作成、マルチステージビルド、Docker Compose、PostgreSQL、DB権限設定、Flywayマイグレーション、機能・永続性・セキュリティ検証を実施。段階00のローカル構築・検証を完了 |
| 12月6〜8日 | 簡易版のAWS基本構成を構築。VPC、NAT Gateway、ECR、ECS Fargate、RDS、ALB、IAM、CloudWatch Logsなどを連携。コンテナ配布・起動時の障害調査、構成検査、停止後の復旧、HTTP正常系、ログの相関を確認 |
| 12月9日〜 | これまでの設計資料、ソースコード、構築・検証記録、学習成果をポートフォリオ向けに整理。転職活動の面談準備と成果整理を優先し、簡易版の後続検証は一時中断。今後、構築・検証を再開する予定 |

## 技術経験の比較

| 観点 | タスク管理 | 会議室予約 | レシピ通常版（設計編） | レシピ簡易版 |
| --- | --- | --- | --- | --- |
| アーキテクチャ | サーバーレス構成 | EC2ベースの3層構成 | BFF・業務APIを分離したコンテナ構成の設計 | コンテナベースの3層構成 |
| アプリケーション | HTML／JavaScript、Python／Lambda | Python／Flask、Gunicorn | BFF、業務API、非同期処理の設計 | React／Spring Boot、Docker |
| 実行基盤 | Lambda、API Gateway | EC2、Auto Scaling | ECS Fargateの構成設計 | ECS Fargate、Service、Run Task |
| データベース | DynamoDB、複合主キー、条件式 | RDS PostgreSQL Multi-AZ、部分ユニークインデックス | Aurora PostgreSQL、RDS Proxy、ER・論理テーブル設計 | RDS PostgreSQL Single-AZ、Flyway、公開ビュー |
| ネットワーク | CloudFront、非公開S3、OAC | Public ALB → Private EC2 → Private RDS、NAT Gateway | VPC Origins、内部ALB、Private REST API、VPC Endpointの設計 | Public ALB → Private ECS Task → Private RDS、NAT Gateway |
| セキュリティ | Cognito、PKCE、JWT、データ単位の認可、IAM | SG、Session Manager、用途別DB権限 | 多層的な認証・認可、TLS、IAM、信頼境界、復元時の権限整合性の設計 | SG、Execution Role、Task Role、Secrets Manager、Parameter Store、用途別DB権限 |
| 可用性・運用 | サーバーレスサービスの連携、Lambdaログ | EC2の希望台数の手動変更・自動置換、監視・通知、障害復旧 | 冗長化、RTO・RPO・SLO、隔離復元、障害試験・運用設計 | ECSのローリング更新設定、ヘルスチェック、停止・再開、ログ管理 |
| 構築・検証 | 静的配信、認証、CRUD、アクセス制御 | ネットワーク、DB、負荷分散、EC2自動復旧 | 要件・技術選定・試験計画・判定基準の策定 | Docker、コンテナ配布、AWS CLI、Bash・Pythonによる構成検査、HTTP・ログ相関 |

各プロジェクトの具体的な構成、技術選定、検証結果、学習成果は、以下の資料にまとめています。

- [サーバーレス タスク管理アプリ](task-manager/)
- [会議室予約管理アプリ](reservation-system/)
- [レシピWebアプリ アーキテクチャ設計（通常版・設計編）](recipe-web-design/)
- [コンテナベース レシピWebアプリ（簡易版）](recipe-web-lite/)

[ポートフォリオへ戻る](README.md)
