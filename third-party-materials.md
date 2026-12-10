# 依存関係と掲載素材

レシピ簡易版のサンプルデータは、掲載する[シードSQL](recipe-web-lite/database/migration/V2__demo_recipes.sql)で確認できます。レシピWebアプリ通常版では、開発のきっかけとなったリュウジ氏のX投稿を引用しています。投稿画像は開発背景の説明に必要な範囲に限定し、掲載箇所に出典と原文へのリンクを明記しています。

## AWS構成図に使用したアイコン

| 項目 | 内容 |
| --- | --- |
| 出典 | [AWS Architecture Icons](https://aws.amazon.com/architecture/icons/)（Amazon Web Services公式配布） |
| 配布版・取得日 | [Icon package `07312026`](https://d1.awsstatic.com/onedam/marketing-channels/website/public/shared/architecture-icon-release/Icon-package_07312026.5846e92413caa21490223536cc97f1269e44fa92.zip)（2026年7月31日版）、2026年12月11日取得（JST） |
| 掲載箇所 | タスク管理、会議室予約、レシピ通常版（設計編）、レシピ簡易版のAWS構成図（SVG・drawio）。ローカルDocker Compose構成図は一般図形で作成 |
| 利用条件 | AWS公式配布ページが顧客・パートナーに認めている構成図作成の用途で、サービスやリソース、ネットワーク境界の識別に使用。AWSの名称・マークの扱いは [AWS Trademark Guidelines](https://aws.amazon.com/trademark-guidelines/) を参照 |
| 素材の形式 | 配布PNGの色・形・比率を維持し、画像メタデータを除いたPNGを図の中に埋め込み。外部通信なしで表示 |

アイコンの権利は各権利者に帰属します。掲載はポートフォリオ内でAWS構成を説明するためのもので、AWSによる提携・推奨・認定を示すものではありません。

## 依存宣言・配布元

| プロジェクト | 依存宣言・入手経路 |
| --- | --- |
| レシピ簡易版 | [Maven依存定義](recipe-web-lite/backend/pom.xml)、[npm依存定義](recipe-web-lite/frontend/package.json)と[ロックファイル](recipe-web-lite/frontend/package-lock.json)、[Dockerfile](recipe-web-lite/Dockerfile)、[Compose設定](recipe-web-lite/compose.yaml)。Maven Central、npmレジストリ、コンテナレジストリ、AWSのRDS CA配布元から取得 |
| 会議室予約管理 | [Python依存定義](reservation-system/app/requirements.txt)。PythonパッケージはPyPI、EC2向けOSパッケージは[User Data](reservation-system/deploy/user-data.sh)でAmazon Linuxのリポジトリから取得 |
| タスク管理 | AWS Lambdaランタイムで[AWS SDK for Python（Boto3）](https://github.com/boto/boto3)を使用。フロントエンドは静的HTML・JavaScript |

| 主な依存 | 上流のライセンスと配布元 |
| --- | --- |
| Spring Boot 4.0.10、AWS SDK for Java 2.59.10 | Apache-2.0。 [Spring Boot](https://github.com/spring-projects/spring-boot) · [AWS SDK for Java](https://github.com/aws/aws-sdk-java-v2) |
| Flyway PostgreSQLモジュール、pgJDBC | FlywayのOSS版はApache-2.0、pgJDBCはBSD-2-Clause。バージョンはMaven親定義の管理対象。 [Flyway](https://github.com/flyway/flyway) · [pgJDBC](https://jdbc.postgresql.org/about/license.html) |
| React／React DOM 19.2.9、Vite 7.3.8、TypeScript 5.9.3 | ReactとViteはMIT、TypeScriptはApache-2.0。 [React](https://github.com/facebook/react) · [Vite](https://github.com/vitejs/vite) · [TypeScript](https://github.com/microsoft/TypeScript) |
| Flask 3.1.3、psycopg 3.3.9、Gunicorn 23.0.0 | FlaskはBSD-3-Clause、psycopgはLGPL-3.0系、GunicornはMIT。 [Flask](https://pypi.org/project/Flask/3.1.3/) · [psycopg](https://pypi.org/project/psycopg/3.3.9/) · [Gunicorn](https://pypi.org/project/gunicorn/23.0.0/) |
| Boto3 | Apache-2.0。バージョンは使用するLambdaランタイムに依存。 [Boto3](https://github.com/boto/boto3) |

依存物はセットアップ時に各配布元から取得します。依存ライブラリやコンテナイメージのバイナリは同梱していません。

本資料では、主要な依存関係の宣言と上流のライセンス・配布元を紹介しています。依存物を再配布する場合は、対象のバージョンと同梱するファイルに応じたライセンス・NOTICE等の条件確認が必要です。

[ポートフォリオへ戻る](README.md)
