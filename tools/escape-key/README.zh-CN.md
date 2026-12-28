# 逃生密钥（Escape key）

逃生密钥能把用户从自己设下的锁里救出来。一把密钥会让所有等待中的设置更改立即生效、关闭设置更改延迟与“我解锁后生效”，并解锁 Commitment Lock。拦截规则本身保持开启。

[English](README.md) · **简体中文**

1. 用户打开篡改防护，点击“被锁在外面了？使用逃生密钥”。Curbox 会显示一个类似 `ABCDE-12345` 的请求码，以及一个发送它的按钮。
2. 你为该请求码生成一把密钥，并选择它的有效期：

   ```bash
   node tools/escape-key/escape-key.mjs make ABCDE-12345 --expires 2h --copy
   ```

   `--expires` 接受 `30m`、`12h`、`3d`、`2w`，或你本地时间的日期，例如 `2026-12-31T18:00`。默认是一天。`--copy`（或 `-c`）会同时把密钥复制到剪贴板。
3. 用户把密钥粘贴到同一个界面里。

一把密钥只在显示该请求码的那台手机上有效，只能用一次，并且只在过期之前有效。使用之后，手机会得到一个新的请求码。如果已设置 Commitment Lock，请求码来自那个应用，由它在解锁前自己校验密钥。

## 私钥

密钥带签名，因为 Curbox 是开源的，内置在代码里的任何东西都是公开的。私钥放在仓库之外的 `~/.config/curbox/escape-key.pem`。请备份它，并且绝不要提交或分享：拿到它的人可以解锁任何一台 Curbox。

`app/.../utils/EscapeKey.kt` 和 `antiuninstall/.../EscapeKey.kt` 里的 `PUBLIC_KEY` 必须与它匹配。可以用下面的命令打印公钥：

```bash
node tools/escape-key/escape-key.mjs public
```

如果私钥丢失或泄露，请用 `keygen` 生成新的一对（先把旧文件移走），然后把新的公钥填进两个应用。手机在更新之前仍会继续接受旧密钥。

## 格式

手机不做签名，只做校验。工具用 ECDSA P-256 和 SHA-256 对文本 `curbox-escape:1:<request>:<expiry>` 签名，其中 `<request>` 是去掉短横线的 10 位请求码，`<expiry>` 是 UTC 时间下自 1970 年起的分钟数。密钥内容是 4 字节的过期时间，后面接 64 字节签名（先 r 后 s），用 Crockford base32 编码，并按每 5 个字符分组。两个应用和这个工具共用同一种格式，所以要改就三处一起改。
