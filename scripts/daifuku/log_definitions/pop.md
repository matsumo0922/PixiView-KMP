# Pop
FANBOX の Proof-of-Possession（PoP）に関するログです。API が PoP を求めて 403 を返したときに、アプリが行った鍵の登録か署名の検証、確定拒否時の強制再ログイン、および認証エラーの表示を記録します。

## attempted
PoP の手続きを 1 回行い、元のリクエストを再送したときのログ。手続きが失敗して再送しなかった場合も送る

- endpoint: !string 100
  - PoP を求められたリクエストの endpoint。post.info など
- required: !string 100
  - 最初の 403 が求めた PoP の種類。register（鍵の登録）、verify（署名の検証）
- key_state: !string 100
  - 手続きで使った鍵の状態。unused、loaded（保存済み）、created（新規）、recreated（作り直し）、unavailable（用意できなかった）
- steps: !string 100
  - 送った pop.* の手順と HTTP status を、送った順に並べたもの。challenge:200,register:200 など。拒否の応答が PoP の種類を求めた場合は verify:403/register のように添える。応答が無い手順の status は none
- error_code: !string 100
  - 試行を終えた拒否応答のサニタイズ済み `error`。force_refresh など。未取得または拒否なしは none
- is_csrf_refreshed: !boolean
  - CSRF token が空だったため、手続きの前に取り直したか
- failure: !string 100
  - 手続きを最後まで進められなかった理由。none、csrf_unavailable、challenge_missing、key_unavailable、network、timeout
- retry_status: !integer
  - 手続きの後に再送した元のリクエストの HTTP status。再送しなかったか、応答を受け取れなかった場合は 0
- minutes_since_last_pop_success: !integer
  - 端末に保存した「最後に PoP が成功した時刻」からの経過分。記録が無い場合は -1
- type: !string 100
  - 「最後に PoP が成功した時刻」からの経過区分（GA4 の登録済みディメンション `type` を共用する）。never、lt_1h、1h_6h、6h_24h、1d_7d、gt_7d
- is_forced: !boolean
  - 強制 pop の再ログインを完了したあと最初の PoP 試行かどうか（GA4 の登録済みディメンション `is_forced` を共用する）。通常ログインでは false

## force_relogin
アプリ側の PoP 自動手続きがどの API でも確定拒否されたときの強制再ログインの結果。強制 PoP ログインの完了から 1 時間は再発動を抑止する

- result: !string 100
  - 発動結果（GA4 の登録済みディメンション `result` を共用する）。triggered は発動、suppressed は強制 PoP ログイン完了から 1 時間未満のため抑止、not_started は再ログイン進行中や状態確認失敗などで開始できなかった場合
- failure: !string 100
  - 発動・抑止の根拠になった失敗の区分（GA4 の登録済みディメンション `failure` を共用する）。key_unavailable、register_400、register_401、register_403、verify_400、verify_401、verify_403、other
- count: !integer
  - その端末で強制再ログインを発動した通算回数
- is_retry: !boolean
  - 2 回目以降の強制再ログインかどうか（GA4 の登録済みディメンション `is_retry` を共用する）。count >= 2 のとき true

## required_shown
投稿詳細の PoP エラーが前面に出た世代ごと。先読みと同一世代の再描画を除外し、errors_shown には含めない。

- endpoint: !string 100
  - PoP を求められたリクエストの endpoint。post.info など
- required: !string 100
  - 403 が求めた PoP の種類。register（鍵の登録）、verify（署名の検証）
