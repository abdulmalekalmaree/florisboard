/*
 * «لوحتي» fork addition. FlorisBoard is licensed under the Apache License,
 * Version 2.0; see LICENSE and the About screen for attribution.
 */
package dev.patrickgold.florisboard.lawhati

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class LawhatiKeyStoreTest : FunSpec({
    test("legacy plaintext is recognised and returned unchanged") {
        LawhatiKeyStore.isEncrypted("AIzaSyExample") shouldBe false
        LawhatiKeyStore.decrypt("AIzaSyExample") shouldBe "AIzaSyExample"
        LawhatiKeyStore.decrypt("") shouldBe ""
    }
    test("encrypted form is recognised; garbage decrypts to empty, never throws") {
        LawhatiKeyStore.isEncrypted("enc:v1:AAAA") shouldBe true
        LawhatiKeyStore.decrypt("enc:v1:not-base64!!") shouldBe ""
    }
    test("blank stays blank when encrypting for storage") {
        LawhatiKeyStore.encryptForStorage("  ") shouldBe ""
    }
})
