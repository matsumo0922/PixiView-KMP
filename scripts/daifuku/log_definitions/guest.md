# Guest
配信された guest（FANBOX の request の組み立てと response の解析）のログです。

## loaded
guest の読込成功ごと。失敗と初期化待ちの状態変化は除外。

- version: !string 100
  - 読込に成功した guest bundle のコミット。ローカルビルドは local
- trigger: !string? 100
  - foreground / background。不明なら省略
