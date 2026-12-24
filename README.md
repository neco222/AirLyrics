<p align="center">
  <img src="docs/assets/dynamiclyrics.png" width="112" height="112" alt="">
</p>
<h1 align="center">DynamicLyrics</h1>
<p align="center">いつもの音楽アプリで再生しながら、曲に合わせて歌詞を表示できる Android アプリです。</p>
<p align="center">
  <a href="https://github.com/neco222/DynamicLyrics/releases">ダウンロード</a> ·
  <a href="PRIVACY.md">プライバシーポリシー</a> ·
  <a href="https://github.com/neco222/DynamicLyrics/issues">不具合・要望</a> ·
  <a href="README.zh-CN.md">简体中文</a>
</p>

<p align="center">
  <img src="fastlane/metadata/android/ja-JP/images/phoneScreenshots/1.png" alt="メディア" width="23%">
  <img src="fastlane/metadata/android/ja-JP/images/phoneScreenshots/2.png" alt="歌詞表示" width="23%">
  <img src="fastlane/metadata/android/ja-JP/images/phoneScreenshots/3.png" alt="設定" width="23%">
  <img src="fastlane/metadata/android/ja-JP/images/phoneScreenshots/4.png" alt="アプリ情報" width="23%">
</p>

画面例の楽曲・歌詞・ジャケットは動作確認用のサンプルです。

## インストール

**Android 8.0 以上の ARM64 端末**で [DynamicLyrics-v1.0.2-arm64-v8a.apk](https://github.com/neco222/DynamicLyrics/releases/download/v1.0.2/DynamicLyrics-v1.0.2-arm64-v8a.apk) をダウンロードし、Android の案内に従ってインストールします。日本語に切り替えるには **Settings → System → Language → 日本語** を選びます。

配布版は、アプリを開いたときや前面に戻したときに、端末の日付で 1 日 1 回 GitHub の更新情報を確認します。新版の案内で **更新** を押すとダウンロードが始まります。完了後に **インストール** を押し、Android で確認してください。**設定 → アプリ情報** のバージョン番号から手動でも確認できます。

## 歌詞を表示する

1. **設定 → システム → 通知へのアクセス** を許可します。
2. 音楽アプリで曲を再生します。DynamicLyrics が再生中のアプリを自動で認識し、**メディア** にジャケット、再生位置、現在の歌詞と前後の行を表示します。
3. 他のアプリに歌詞を重ねるには **設定 → システム → 他のアプリの上に表示** を許可します。フローティング歌詞は初期設定でオンです。画面の左上に左揃えで表示され、**歌詞表示** で位置や文字の大きさ、色を調整できます。

**メディア → システムを有効にする** は初期設定でオンです。オフにすると、個別の設定を残したまま曲の認識、歌詞の同期、Bluetooth と Discord への送信が止まります。**フローティング歌詞を非表示にしても、Bluetooth と Discord は使えます。**

### 歌詞の取得元を選ぶ

**設定 → 歌詞** で取得元と検索順を選べます。手元の LRC や TTML を読み込み、曲に合わせてタイミングを調整することもできます。

Apple Music から歌詞を取得する場合は、有効なサブスクリプションが必要です。**設定 → 歌詞 → Apple Music アカウント** でサインインし、取得元に Apple Music を選びます。曲や地域によっては歌詞がありません。別の取得元や手元の歌詞を使う場合、DynamicLyrics 内でのサインインは不要です。

別のバージョンの歌詞が出たら、**設定 → 歌詞 → 現在の曲の歌詞 → 歌詞を検索** で目的の歌詞を開き、**再生中の曲に適用** を押します。

## Bluetooth 機器の曲名欄に歌詞を表示する

対象は、この端末の**純正 Apple Music アプリ**で再生している曲です。再生は Apple Music に任せたまま、取得元を問わず同期歌詞を 1 行ずつ表示できます。

「Bluetoothに歌詞を表示」は初期設定でオンです。**すべての機器が対象になります。** 表示先は **歌詞表示** または **設定 → システム** から変更できます。Android 12 以上では **付近のデバイス** を許可してください。

| 設定 | 表示する機器 |
| --- | --- |
| ブラックリスト（初期設定） | チェックした機器を除外します。初めは何も選ばれていません。 |
| ホワイトリスト | チェックした機器だけに表示します。未選択ならどの機器にも表示しません。 |

対象外の Bluetooth オーディオ機器が 1 台でも接続されていると、すべての機器への歌詞表示が止まります。

曲名欄に現在の歌詞、アーティスト欄に「曲名・アーティスト名」を表示します。最初の行の前や同期歌詞がないときは曲名欄が空になり、一時停止中はその位置の歌詞を保ちます。再生、一時停止、曲送り、曲戻しの操作は Apple Music に転送します。

Android の仕組み上、ロック画面やスマートウォッチにも歌詞が出ることがあります。曲名の更新やジャケット表示は端末と受信機に依存します。Android 15 のエミュレーター、テスト用プレーヤー、仮想 Bluetooth 受信機で歌詞・ジャケット・再生操作を確認しました。**純正 Apple Music とテスラ実車を組み合わせた動作は未検証です。**

## Discord に再生中の曲を表示する

**初期設定はオフです。** [LRCHub](https://lrchub.coreone.work) を通じて Discord のアクティビティに表示します。

1. **設定 → Discord** から [LRCHub のマイページ](https://lrchub.coreone.work/mypage) を開き、**Discordに連携する** で追加認可を済ませます。Discord 側でもアクティビティ共有をオンにします。
2. LRCHub の **復活の呪文** を入力し、**保存** を押します。端末内に暗号化して保存し、接続を確認します。保存だけでは共有は始まりません。
3. 送信内容を確認し、**Discordで共有** をオンにします。呪文を変更・削除するには、先に共有をオフにしてください。

マイページでは **表示名・見出し・小見出し1・小見出し2** の各欄に、`{title}`（曲名）、`{artist}`（アーティスト）、`{album}`（アルバム）、`{lyrics}`（現在の歌詞 1 行）を自由に組み合わせて表示できます。

共有をオンにした時点で一時停止中なら、再生するまで曲情報を送りません。再生を一時停止すると、最長 3 分で更新が止まり、再生すると自動で再開します。Discord の表示は、LRCHub が最後に更新を受け取ってから最長で約 3 分残ることがあります。

共有中は送信元のアプリ名（DynamicLyrics）、曲情報、再生状態と位置、歌詞 1 行、ジャケットを LRCHub に送ります。Spicy Lyrics など書き出しが制限された歌詞は送りません。**ジャケットは公開 URL を知る人なら誰でも最長 24 時間閲覧できます。** 復活の呪文やアカウント情報を公開しないでください。詳しくは[プライバシーポリシー](PRIVACY.md)をご確認ください。

## 保存した歌詞の移行

DynamicLyrics のアプリ ID は `jp.neco222.dynamiclyrics` です。他のアプリの設定や歌詞は自動で移行されません。歌詞を ZIP で書き出した場合は、展開してから曲ごとに読み込んでください。保存済みの曲には[一括置換](docs/USER_GUIDE.md#manage-saved-lyrics-in-batches)も使えます。

## 資料とライセンス

[使い方とトラブル対処（英語）](docs/USER_GUIDE.md) · [歌詞ファイルの形式（英語）](docs/LYRICS_FORMAT.md) · [ビルドと開発（英語）](docs/CONTRIBUTING.md)

DynamicLyrics は [neco222](https://github.com/neco222) が開発・管理し、[MIT ライセンス](LICENSE) で公開しています。元のコードと DynamicLyrics での変更分の著作権表示は、[APK に同梱するライセンス](app/src/main/assets/licenses/DynamicLyrics.txt)にも記載しています。

[waylyrics](https://github.com/waylyrics/waylyrics)、[Lyrics-Helper](https://github.com/ChouChiu/Lyrics-Helper)、[Bluerics](app/src/main/assets/licenses/Bluerics.txt) の開発者と翻訳にご協力いただいた皆さんに感謝します。ライブラリ、辞書、フォントの利用条件は[第三者ライセンス](app/src/main/assets/third_party/)と[著作権表示](app/src/main/assets/third_party/lyrics-helper/NOTICE)をご覧ください。
