# Netting

Android向けリアルタイム通信量モニター。Liquid Glass × Material 3。

- パッケージ名: `dev.netting.muse`
- バージョン: `0.2.0` (versionCode 5)
- minSdk 26 / targetSdk 35

## 機能

設定画面を除くすべて（速度・接続・電池・累計・アプリ別リスト）を
**1つのメイン画面**にまとめています。設定画面は権限・Shizuku・詳細情報用です。

- **現在の通信速度**を **0.1秒間隔**で更新、単位は **bps**（Kbps / Mbps / Gbps）
  - 受信・送信を分けて表示、直近60秒のグラフ、ピーク・平均・経過時間、セッションリセット
- **累計使用量**
  - このセッション（Wi-Fi等 / モバイル内訳つき）
  - 端末起動後（Wi-Fi等 / モバイルの割合バーつき）
  - 今日0時から（使用状況アクセス許可時）
- **接続種別**: Wi-Fi / モバイル / 有線LAN / VPN、SSID、リンク速度、IP、DNS、従量制、データセーバー
- **4G / 5G判定**: `TelephonyManager.dataNetworkType` + `TelephonyDisplayInfo` の
  override（5G NSAも「5G (NSA)」と表示）。キャリア名、ローミングも表示
- **電池残量**: %、充電状態、電源種別、温度、電圧、電流、健康状態
- **アプリ別使用量リスト**: **1日 / 1週間 / 1ヶ月 / 6ヶ月 / 1年**で切り替え
  - Wi-Fi + モバイル合計、使用量順、割合バー、検索、システムアプリ表示切替
  - タップで詳細（受信/送信、Wi-Fi/モバイル内訳、UID）
- **通信プラン設定はありません**

## UI

[liquidglassdesign.com/prompts](https://liquidglassdesign.com/prompts) の
Liquid Glass の要素（すりガラスの半透明パネル、光沢のあるスペキュラエッジ、
鮮やかなグラデーション、大きな角丸、色鮮やかな背景の上に重なるレイヤー、
浮遊するピル型タブバー）を、Material 3 のカラーロール（ダイナミックカラー対応）、
タイポグラフィ、シェイプ、コンポーネント（セグメンテッドボタン、検索フィールド、
ボトムシート等）と組み合わせています。ライト / ダーク両対応。

## 権限

| 権限 | 用途 | 必須 |
|---|---|---|
| 使用状況へのアクセス | アプリ別・今日の使用量 | アプリ別表示に必要 |
| 電話権限 (`READ_PHONE_STATE`) | 4G / 5G判定 | 任意 |
| 位置情報 / 近くのWi-Fi | SSID表示 | 任意 |

**インターネット権限はありません。** 計測データは端末の外に出ません。

### Shizuku（任意）

Shizukuが起動していてNettingを許可すると、アプリ内ボタンから
使用状況アクセスと電話権限をまとめて付与できます
（`cmd appops set ... GET_USAGE_STATS allow` / `pm grant ... READ_PHONE_STATE`）。
Shizukuがなくても、設定画面から手動で許可すれば全機能使えます。

## 注意

- アプリ別集計は `NetworkStatsManager` の履歴を使います。Androidが保持する
  履歴の範囲で集計するため、端末によっては6ヶ月・1年分すべてが
  残っていない場合があります。
- 速度は100msサンプルのバーストを軽く平滑化して表示します（更新は0.1秒ごと）。
- データ量はキャリア方式（1GB = 1000MB）で表示します。

## ビルド

JDK 17 と Android SDK（platform 35 / build-tools 35）があれば:

GitHub Actions（`.github/workflows/build.yml`）が push のたびに
ユニットテストと release APK のビルドを行い、APKを artifact として保存します。

ローカルでは Gradle 8.9 で:

```sh
gradle assembleRelease   # app/build/outputs/apk/release/app-release.apk
gradle testDebugUnitTest
```

releaseビルドはサイドロード用にデバッグキーで署名しています。
正式配布する場合は自分のキーに差し替えてください。
