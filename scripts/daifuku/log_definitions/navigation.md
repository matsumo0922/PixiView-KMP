# Navigation
アプリ内の画面遷移に関するイベント

## open_url
明示的なリンク操作の OS 受付またはブラウザ表示結果ごと。自動リンクとページ読込を除外。

- url: !string 100
  - 許可ホストと固定パターンのみ。未知は other
- referrer: !string 100
  - 遷移元または表示契機の画面。投稿表示は直前の固定画面名、通知指定先は notification、履歴なしは unknown。操作では開始画面の固定名
- is_success: !boolean
  - 操作がイベント固有の成功条件を満たすか
- type: !string 100
  - plan / support / other
