# Search

## executed
検索世代ごとの最初の取得結果。追加読込、旧世代の遅着と空入力を除外。初回の失敗後、同じ世代での再試行の結果は送信しない。端末内検索は入力停止 350 ms ごと。

- type: !string 100
  - creator / tag / creator_posts
- result: !string 100
  - found / empty / error
- referrer: !string 100
  - 検索画面に入る前の画面の固定名。履歴なしは unknown
