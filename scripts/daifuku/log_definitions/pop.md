# Pop
FANBOX の Proof-of-Possession（PoP）に関するログです。API が PoP を求めて 403 を返したときに、アプリが行った鍵の登録か署名の検証の結果を数えます

## attempted
PoP の手続きを 1 回行い、元のリクエストを再送したときのログ。手続きが失敗して再送しなかった場合も送る

- endpoint: !string 64
  - PoP を求められたリクエストの endpoint。post.info など
- required: !string 16
  - 最初の 403 が求めた PoP の種類。register（鍵の登録）、verify（署名の検証）
- key_state: !string 16
  - 手続きで使った鍵の状態。unused、loaded（保存済み）、created（新規）、recreated（作り直し）、unavailable（用意できなかった）
- steps: !string 100
  - 送った pop.* の手順と HTTP status を、送った順に並べたもの。challenge:200,register:200 など。拒否の応答が PoP の種類を求めた場合は verify:403/register のように添え、それ以外の error を返した場合は register:401/general_error のようにその値を添える。応答が無い手順の status は none
- is_csrf_refreshed: !boolean
  - CSRF token が空だったため、手続きの前に取り直したか
- failure: !string 32
  - 手続きを最後まで進められなかった理由。none、csrf_unavailable、challenge_missing、key_unavailable、network、timeout
- retry_status: !integer
  - 手続きの後に再送した元のリクエストの HTTP status。再送しなかったか、応答を受け取れなかった場合は 0
