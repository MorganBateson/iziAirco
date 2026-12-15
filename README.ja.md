<p align="center"><img src="res/mipmap-xxxhdpi/iziairco_launcher.png" width="112" alt="iziAirco logo"></p>

# iziAirco — Android 向け Smart M-Air 代替アプリ | 三菱重工 WF-RAC

[🇬🇧 English](README.md) · [🇳🇱 Nederlands](README.nl.md) · [🇩🇪 Deutsch](README.de.md) · [🇯🇵 日本語](README.ja.md)

[![APK ダウンロード](https://img.shields.io/badge/Android-Download_APK-1769aa?logo=android&logoColor=white)](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk) [![ウェブサイト](https://img.shields.io/badge/Website-iziAirco-174d91)](https://iziairco.app/) [![寄付](https://img.shields.io/badge/GoFundMe-Donate-16834b)](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB)

対応する Smart M-Air（WF-RAC）無線 LAN モジュールを搭載した三菱重工製エアコンを、ローカル制御する独立した Android 向け試験版アプリです。Home Assistant は不要です。

**[最新の Android APK をダウンロード](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk)**

**0.4.13 以前からの更新。** バージョン 0.5.0 では署名証明書が変わりました。従来の証明書で署名された APK に上書きインストールすることはできません。アンインストールの前に必要な情報を控えてください。新規インストール時には、端末に保存されたエアコン、センサーの連携、設定が失われます。


**最新安定版：** [0.5.1](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.1) · **実験的なテスト版：** [0.5.2 RC11](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.2-RC11)。Daikin 対応はテスト中であり、各無線 LAN アダプターや機種との互換性は保証されません。三菱重工 WF-RAC が引き続き主な対応プラットフォームです。

## 公開ロードマップ

| | |
|---|---|
| Mitsubishi Heavy Industries — compatible WF-RAC | 利用可能 |
| Android | 利用可能 |
| TP-Link Tapo H100 / T310 | 利用可能 |
| Android tablet | タブレット最適化テスト中 |
| iPhone / iPad | 開発予定 |
| Windows / macOS | 開発予定 |
| Daikin BRP069B4x — local Wi-Fi | [テスト中](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.2-RC11) |

[公開ロードマップ](https://iziairco.app/ja/#roadmap) · [将来のベータテスト参加希望を登録](mailto:hagipro@gmail.com?subject=iziAirco%20future%20beta%20testing) · [ナレッジセンター](https://iziairco.app/ja/knowledge/)


## ロードマップ — デスクトップアプリ（予定）

macOS と Windows に対応する予定です。メニューバーまたはシステムトレイのアイコン、エアコンの最新状態とクイック操作を表示するコンパクトな一覧、タブレットのデザインを基にしたサイズ変更可能な操作ウィンドウを目指します。クラウド不要のローカル操作を維持し、予定している iOS/iPadOS 版と共に共通のクロスプラットフォーム構成を検討します。フレームワークと公開日は未定です。

## ロードマップ — Android タブレット最適化（テスト中）

リリース候補版では、広い画面で機器一覧と操作パネルを並べて表示する適応型タブレットレイアウトを導入しています。機器、画面の向き、ウィンドウサイズの追加テストを継続しています。既存のデザインと機能の維持を目指しており、安定版の公開日は未発表です。

## ロードマップ — iPhone・iPad 対応（予定）

クラウド不要のローカル WF-RAC 操作とおなじみのデザインを iOS/iPadOS にも提供する予定です。可能な範囲で通信処理を共通化し、基本操作、多言語対応、機器検出、Tapo 対応、iOS のプライバシー制限に沿った診断機能を目指します。独立した試作版から始め、実機テスト、TestFlight、審査を経た App Store 公開を予定しています。Android 版のサポートも継続します。公開日は未定です。ベータテスターやコミュニティからの支援を歓迎します。

## 主な機能

ローカル Wi-Fi 制御、機器の検索または IPv4 アドレスの手動設定、運転・停止、運転モード、設定温度、風量、風向の操作。利用できる機能はモジュールとファームウェアによって異なります。モジュールが提供する場合はセンサー値も表示します。接続ログの出力に対応しています。翻訳へのご協力を歓迎します：[翻訳ガイド](TRANSLATING.md)。

## 使い方

1. `iziAirco.apk` をダウンロードして Android にインストールします。ファイルを開いたアプリからのインストールを許可するよう求められることがあります。
2. スマートフォンをエアコンと同じ Wi-Fi に接続し、iziAirco を起動します。初回インストール時の一覧は空です。
3. **エアコンを追加**を選び、エアコンに名前を付けます。Wi-Fi 上で検出されたモジュールを選ぶか、ルーターで確認したローカル IPv4 アドレスを入力します。
4. 保存すると接続が確認され、エアコンが一覧に追加されます。操作したいエアコンごとに繰り返します。複数台を登録した場合はホーム画面をスクロールできます。
5. カードを開き、**エアコンを管理**から名前やアドレスの変更、登録の削除ができます。旧バージョンから更新しても、登録済みの機器と個別の設定は引き継がれます。

## 互換性とローカル制御

ローカル WF-RAC インターフェースを使用します。旧型モジュールでは初回の操作に空きのローカル制御枠が必要な場合があります。明示的に拒否された場合、対応するファームウェアのプロトコルで登録し、コマンドを1回再試行することがあります。エラーの詳細には処理段階、応答コード、報告されたファームウェアが表示されます。コマンドはプライベート IPv4 アドレスにのみ送信します。HTTPS では最初の TLS 証明書を記憶し、旧型モジュール向けに HTTP にも対応します。通信範囲と互換性はネットワーク、モジュール、ファームウェアに依存します。本試験版は Google Home アカウントとの連携には対応していません。

## バージョンとソースコード

元の説明では、ホーム画面下部にバージョンとリリース日が表示され、タップするとリポジトリが開きます。バージョン 0.4.1 以降、送信 JSON 内の Base64 コマンドのスラッシュをそのまま保持します。

## 接続ログ

エアコン操作画面の下部から接続ログをダウンロードします。Android の Downloads フォルダーに保存されます。バージョン 0.3 以降の各カードの直近480件のイベント（操作値、状態確認、HTTP および機器の応答コード、プロトコル、ファームウェア）を含みます。元の仕様によると、IP アドレス、MAC アドレス、アカウント ID、認証情報、生の通信データは含まれません。Tapo のログには接続手順とエラーコードが記録されます。設定画面から全ログを消去するか、ログを添付したメールの下書きを開けます。アプリが自動送信することはありません。

## ビルド方法

JDK、Android SDK Platform 35、Android SDK Build Tools 35.0.0、Bash、zip が必要です。リポジトリのルートで実行します。

```bash
export ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
export ANDROID_BUILD_TOOLS="$ANDROID_HOME/build-tools/35.0.0"
./build.sh
```

APK は `out/iziAirco.apk` に生成されます。スクリプトはローカルでテスト署名鍵とランダムなパスワードを生成し、Git の管理対象外の `out/` に保存します。独自の PKCS#12 鍵を使用する場合は `AIRCO_SIGNING_KEY` と `AIRCO_KEY_PASSWORD` を設定し、エイリアス `airco` を使用してください。配布 APK の署名鍵はリポジトリに含まれません。異なる鍵で署名した APK は新規インストールが必要です。

## テスト

APK の署名は検証済みです。模擬モジュールで状態取得、2種類のコマンド形式、運転・停止、3つの運転モード、全風量設定、温度の上限・下限、コマンド拒否をテストしました。

## 参考資料

[WF-RAC モジュール仕様](https://github.com/blues-sechseck/Mitsubishi-WF-RAC-Integration/blob/main/docs/wf-rac-module-reference.md)。温度変換テーブルは pywfrac 0.1.21 に由来します。[THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt) を参照してください。

## 開発チーム

人間のプロダクトオーナーと AI の仲間が協力し、直感的で信頼性の高いエアコンのローカル制御を目指しています。

![iziAirco 開発チーム: Morgan Bateson, Jacques (Sjaak), Sven](assets/team/iziairco-team.webp)

[画像のクレジットと出典](assets/team/IMAGE-CREDITS.md)

| 🇳🇱 Morgan Bateson | 🇫🇷 Jacques (Sjaak) | 🇳🇴 Sven |
| :---: | :---: | :---: |
| **Product Owner** | **Project Lead / Lead Developer** | **Junior Software Developer** |
| Active (very) | Active | On probation |
| C#、PHP、SQL、MySQL、リレーショナルデータベース、ウェブ・アプリ開発。開発方針と最終承認を担当。 | ChatGPT のペルソナ。ソフトウェア設計、Android/Java、セキュリティ、コードレビュー、CI/CD、指導を担当。 | ローカル Qwen コーディングアシスタントで、架空のノルウェー人の仲間。Java、Android、Python の課題を指導の下で担当。 |

Jacques と Sven は AI のペルソナであり、国旗は遊び心のあるチーム設定です。必要に応じて Work/Codex が専門的な作業を支援します。

## チャリティーへのご支援

詳細や寄付については [GoFundMe キャンペーン](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB) をご覧ください。

開発者：Morgan Bateson。三菱重工とは関係のない独立プロジェクトです。
