# Navigation
アプリ内の画面遷移に関するイベント

## open_url
明示的なリンク操作の OS 受付またはブラウザ表示結果ごと。自動リンクとページ読込を除外。

- url: !string 100
  - 許可ホストと固定パターンのみ。未知は other
- referrer: !string 100
  - 操作した画面の固定名（LibraryHome、PostDetail など）。履歴なしは unknown
- is_success: !boolean
  - Android は起動処理が成功したか、iOS はアプリ内ブラウザの表示が完了したか、または OS が外部 URL を受理したか。ページの読み込み結果は含まない
- type: !string 100
  - plan / support / other
