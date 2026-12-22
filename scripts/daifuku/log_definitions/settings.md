# Settings
アプリの設定に関するログ

## update
確定した設定の変更ごと。保存失敗と同値を除外。Cookie の移行は成功時のみ。

- property_name: !string 100
  - 変更対象の設定名
- old_value: !string 100
  - 変更前の設定値。保存先は set / unset、移行は空文字
- new_value: !string 100
  - 保存済みの設定値。保存先は set / unset、移行は成功と件数
- source: !string 100
  - 利用者の操作は manual、初回時刻・既定タブは default、Plus 同期は sync、Cookie 移行成功は migration
