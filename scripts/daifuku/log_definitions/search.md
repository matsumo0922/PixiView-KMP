# Search

## executed
検索世代ごとの最初の取得結果。追加読込、旧世代の遅着と空入力を除外。端末内検索は入力停止 350 ms ごと。

- type: !string 100
  - creator / tag / creator_posts
- result: !string 100
  - found / empty / error
- referrer: !string 100
  - 遷移元または表示契機の画面。投稿表示は直前の固定画面名、通知指定先は notification、履歴なしは unknown。操作では開始画面の固定名
