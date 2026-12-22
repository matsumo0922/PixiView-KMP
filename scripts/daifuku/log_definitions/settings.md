# Settings
アプリの設定に関するログ

## update
確定した設定の変更ごと。保存失敗と同値を除外。Cookie 移行は成功と失敗の結果ごとに送信し、開始とログアウト再開を除外。旧データの削除失敗は移行成功とは別に 1 件記録する。

- property_name: !string 100
  - 変更対象の設定名。Cookie 移行は cookie_migration
- old_value: !string 100
  - 変更前の設定値。保存先は set / unset、移行は空文字
- new_value: !string 100
  - 保存済みの設定値。保存先は set / unset、移行は succeeded（件数付き）、fallback at LEGACY_READ（旧データ読込失敗）、fallback at SECURE_COMMIT（保存失敗）、cleanup pending（旧データ削除失敗）
- source: !string 100
  - 利用者の操作は manual、初回時刻・既定タブは default、Plus 同期は sync、Cookie 移行結果は migration
