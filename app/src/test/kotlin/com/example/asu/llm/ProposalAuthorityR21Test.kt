package com.example.asu.llm

import org.json.JSONObject
import org.junit.Test

class ProposalAuthorityR21Test {
    @Test fun onlyOriginalTargetAndAction() {
        fun permits(text: String, action: String, target: String) =
            SemanticProposalValidator.validate(text, JSONObject().put("action",action).put("target",target).toString()).accepted
        check(permits("cari di web kaktus","webSearch","kaktus"))
        check(!permits("cari di web kaktus","webSearch","anggrek"))
        check(!permits("cari di web kaktus","openApp","Settings"))
        check(!permits("cari di web kaktus","runTermux","cat file.txt"))
        check(!permits("Simulasi saja: cari di web kaktus","webSearch","kaktus"))
        check(!permits("Jelaskan kalimat “cari di web kaktus”","webSearch","kaktus"))
    }
}
