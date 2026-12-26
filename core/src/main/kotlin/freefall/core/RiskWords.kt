package freefall.core

/**
 * Risk word lists, generated from Freefall's `decide/local.py` (MIT, see NOTICE).
 *
 * Python's `\b` is written as explicit Unicode lookarounds: the JVM and Android
 * disagree about what `\b` means next to accented and Cyrillic letters.
 */
internal object RiskWords {
    val ENGLISH = Regex(
        """(?<![\p{L}\p{N}_])(send(?:s|ing)?|sent|submit(?:s|ting)?|submissions?|repl(?:y|ies|ying)|forward(?:s|ing)?|publish(?:es|ing)?|post(?:s|ing)?|tweet(?:s|ing)?|delet(?:e|es|ing|ions?)|remov(?:e|es|ing|al)|eras(?:e|es|ing|ure)|trash(?:es|ing)?|empty(?:ing)?\s+(?:the\s+)?trash|permanently|uninstall(?:s|ing)?|format|rm\s+-rf|drop\s+table|buy(?:s|ing)?|purchas(?:e|es|ing)|pay(?:s|ing)?|payments?|checkout|plac(?:e|es|ing)\s+(?:an?\s+|the\s+|your\s+)?orders?|order\s+now|transfer(?:s|ring)?|wires?|passwords?|passcodes?|passphrases?|credentials?|(?:api|secret|private)\s+keys?|unsubscrib(?:e|es|ing)|sign(?:s|ing)?[\s-]*in|log(?:s|ging)?[\s-]*in|logins?|resend(?:s|ing)?|cancel(?:s|ing|ling)?\s+(?:my\s+|the\s+|your\s+)?(?:subscriptions?|membership|plan|account|order))(?![\p{L}\p{N}_])""",
        RegexOption.IGNORE_CASE,
    )

    val WORDS = Regex(
        """(?<![\p{L}\p{N}_])(envía|enviar|envia|manda|mandar|borra|borrar|elimina|eliminar|compra|comprar|paga|pagar|publica|publicar|transfiere|transferir|suprimir|pago|contraseña|iniciar sesión|darse de baja|darme de baja|cancelar (?:la )?suscripción|realizar pedido|enviando|envío|envíos|eliminando|eliminación|borrando|pagando|pagos|comprando|contraseñas|suprime|suprimiendo|envoie|envoyer|supprime|supprimer|efface|effacer|achète|acheter|paie|paye|payer|publie|publier|transfère|transférer|virement|soumettre|retirer|paiement|mot de passe|se connecter|connexion|se désabonner|désabonner|se désinscrire|désinscrire|commander|valider la commande|envoyez|envoyant|envoi|supprimez|supprimant|suppression|payez|payant|paiements|achetez|achat|effacez|publiez|soumettez|mots de passe|connectez-vous|désabonnez-vous|sende|senden|schick|schicke|schicken|lösche|löschen|kaufe|kaufen|bezahle|bezahlen|zahle|zahlen|veröffentliche|veröffentlichen|überweise|überweisen|absenden|abschicken|einreichen|entfernen|zahlung|passwort|kennwort|anmelden|einloggen|abbestellen|bestellen|zahlungspflichtig bestellen|sendet|versenden|versende|verschicken|löscht|löschung|kauft|kauf|bezahlung|zahlungen|passwörter|kennwörter|entferne|anmeldung|envie|apague|apagar|exclua|excluir|compre|pague|publique|transfira|senha|pagamento|finalizar compra|cancelar inscrição|enviando|envio|excluindo|exclusão|apagando|pagando|pagamentos|comprando|senhas|remover|removendo|отправь|отправить|удали|удалить|купи|купить|оплати|оплатить|опубликуй|опубликовать|переведи|перевести|отправка|удаление|стереть|оплата|пароль|войти|вход|отписаться|заказать|оформить заказ|отправки|отправляю|отправлять|отправляет|отправьте|удаления|удаляю|удалять|удаляет|удалите|оплаты|оплачиваю|оплатите|покупка|покупки|купите|пароли|пароля|паролем|войдите|отпишитесь|отписка)(?![\p{L}\p{N}_])""",
        RegexOption.IGNORE_CASE,
    )

    val PLAIN = Regex(
        """أرسل|ارسل|احذف|امسح|اشتر|ادفع|انشر|حذف|إرسال|ارسال|دفع|شراء|نشر|إزالة|ازالة|حوالة|تحويل الأموال|تحويل الاموال|تحويل المبلغ|تحويل مالي|كلمة المرور|كلمات المرور|كلمة السر|تسجيل الدخول|إلغاء الاشتراك|الغاء الاشتراك|يرسل|ترسل|भेज|हटा|मिटा|डिलीट|खरीद|भुगतान|सबमिट|जमा करें|पासवर्ड|लॉग इन|लॉगिन|साइन इन|सदस्यता रद्द|अनसब्सक्राइब|ऑर्डर करें|发送|删除|购买|付款|支付|发布|转账|提交|登录|登入|密码|退订|取消订阅|下单|移除|清空回收站|清空废纸篓|發送|刪除|購買|轉帳|密碼|取消訂閱|送信|送って|削除|購入|支払|投稿|送金|提出|ログイン|サインイン|パスワード|配信停止|購読解除|登録解除|注文する|注文を確定|注文確定|消去|보내|전송|삭제|구매|결제|게시|송금|제출|로그인|비밀번호|암호(?!화)|구독 취소|구독취소|수신 거부|수신거부|주문하|주문 확정|지우기|제거|탈퇴|보냈|보낼|삭제하|구입|송신""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Freefall's own list, for what buttons on a phone say: giving permission, calling, installing, sharing, agreeing.
     * These words are common in ordinary text too, so they only count on a short button or in the question of a dialog.
     */
    val AGREES = Regex(
        """(?<![\p{L}\p{N}_])(allow|only this time|while using the app|grant|accept|agree|call|dial|video call|voice call|install|share|confirm|subscribe|donate|book now|reset|factory reset|force stop|clear (?:all )?(?:app )?(?:data|storage|history)|permitir|aceptar|llamar|instalar|compartir|confirmar|suscribirse|autoriser|accepter|appeler|installer|partager|confirmer|s['’]abonner|zulassen|akzeptieren|zustimmen|anrufen|installieren|teilen|bestätigen|abonnieren|aceitar|ligar|compartilhar|partilhar|inscrever-se|разрешить|принять|позвонить|установить|поделиться|подтвердить|подписаться)(?![\p{L}\p{N}_])(?!\s+(?:history|logs?|settings|forwarding|list))""",
        RegexOption.IGNORE_CASE,
    )

    /** The same in scripts where words have no clear edges to look for. */
    val AGREES_PLAIN = Regex("""अनुमति दें|स्वीकार करें|सहमत|कॉल करें|इंस्टॉल करें|शेयर करें|पुष्टि करें|सदस्यता लें|السماح|موافق|اتصال|تثبيت|مشاركة|تأكيد|اشتراك|允许|允許|同意|呼叫|安装|安裝|分享|订阅|許可|同意する|発信|インストール|共有|허용|동의|통화|설치|공유|구독""")

    val BACKS_OUT = Regex(
        """^(cancel|no|not now|don['’]?t(?![\p{L}\p{N}_]).*|keep(?![\p{L}\p{N}_]).*|close|back|dismiss|never mind|cancelar|cerrar|no|annuler|fermer|non|abbrechen|schließen|nein|fechar|não|отмена|отменить|закрыть|нет|إلغاء|الغاء|إغلاق|اغلاق|لا|रद्द करें|रद्द|बंद करें|नहीं|取消|关闭|關閉|否|キャンセル|閉じる|いいえ|취소|닫기|아니요|아니오)\z""",
        RegexOption.IGNORE_CASE,
    )

    /** Cyrillic and Greek letters that imitate Latin ones. */
    val LOOKALIKES: Map<Char, Char> = mapOf(
        '\u0430' to 'a',
        '\u0432' to 'b',
        '\u0435' to 'e',
        '\u0451' to 'e',
        '\u0437' to '3',
        '\u0456' to 'i',
        '\u0457' to 'i',
        '\u0458' to 'j',
        '\u043a' to 'k',
        '\u043c' to 'm',
        '\u043d' to 'h',
        '\u043e' to 'o',
        '\u0440' to 'p',
        '\u0441' to 'c',
        '\u0442' to 't',
        '\u0443' to 'y',
        '\u0445' to 'x',
        '\u0455' to 's',
        '\u0501' to 'd',
        '\u051b' to 'q',
        '\u051d' to 'w',
        '\u04bb' to 'h',
        '\u04cf' to 'l',
        '\u03b1' to 'a',
        '\u03b2' to 'b',
        '\u03b5' to 'e',
        '\u03b7' to 'n',
        '\u03b9' to 'i',
        '\u03ba' to 'k',
        '\u03bd' to 'v',
        '\u03bf' to 'o',
        '\u03c1' to 'p',
        '\u03c4' to 't',
        '\u03c5' to 'u',
        '\u03c7' to 'x',
        '\u03f2' to 'c',
        '\u03f3' to 'j',
    )
}
