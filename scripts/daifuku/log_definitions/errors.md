# Errors

## shown
前面の全画面エラーの世代ごと。表示前と専用 PoP 表示を除外し、同一世代の再描画では再送しない。

- screen_route: !string 100
  - 遷移先の画面。エラー表示先の固定名または startup
- error_kind: !string 100
  - 表示したエラーの FanboxErrorKind または session_unreadable / unknown
- is_retry: !boolean
  - エラーから再試行した後、内容の表示に成功する前の失敗か
