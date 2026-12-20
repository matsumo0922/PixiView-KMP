# Navigation
アプリ内の画面遷移に関するイベント

## navigate
画面遷移したときのログ

- screen_route: !string 2000
  - 遷移先の画面
- referer: !string 2000
  - 遷移元の画面

## open_url
明示的な外部リンク操作の結果。投稿本文の自動リンクは送信しない

- url: !string 2000
  - 外部リンクの URL（クエリとフラグメントを除く）
- referer: !string 2000
  - 遷移元の画面
- is_success: !boolean
  - Android は起動処理が成功したか、iOS はアプリ内ブラウザの表示が完了したか、または OS が外部 URL を受理したか。ページの読み込み結果は含まない

