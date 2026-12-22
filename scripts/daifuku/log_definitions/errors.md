# Errors

## shown
前面の全画面エラーの世代ごと。表示前と専用 PoP 表示を除外し、同一世代の再描画では再送しない。

- screen_route: !string 100
  - 遷移先の画面。エラー表示先の固定名または startup
- error_kind: !string 100
  - ログイン確認不能の理由（FanboxErrorKind）。全画面エラーは FanboxErrorKind または session_unreadable / unknown
- is_retry: !boolean
  - 同種操作の再試行か
