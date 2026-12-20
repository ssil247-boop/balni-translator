package com.balni.translator.phone

import android.app.Activity
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

/**
 * **펌업 비밀번호 입력 다이얼로그 게이트** (내비 v5.0~v5.1 과 같은 방식).
 *
 * - 비밀번호가 필요한 동작(폰·안경 업데이트 다운로드 시작)을 실행하기 전에 호출한다.
 * - 입력란은 **매번 완전 공란**으로 시작한다 — 저장·자동 채우기 없음(`importantForAutofill = NO`,
 *   `setSaveEnabled(false)`), 힌트에 숫자를 노출하지 않는다(`"비밀번호 입력"`).
 * - 4자리 숫자 마스킹 입력(`numberPassword`). 틀리면 `"비밀번호가 맞지 않습니다."` 를 보여 주고
 *   다이얼로그를 닫지 않은 채 입력란만 비운다. 맞으면 닫고 [onVerified] 를 실행한다.
 */
object UpdatePasswordGate {

    fun prompt(activity: Activity, onVerified: () -> Unit) {
        val density = activity.resources.displayMetrics.density
        val input = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(UpdatePasswordPolicy.LENGTH))
            hint = UpdatePasswordPolicy.HINT
            text.clear()
            setText("")
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setSingleLine(true)
            textSize = 20f
        }
        val pad = (16 * density).toInt()
        val wrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(UpdatePasswordPolicy.TITLE)
            .setMessage(UpdatePasswordPolicy.MESSAGE)
            .setView(wrap)
            .setPositiveButton("확인", null)
            .setNegativeButton("취소", null)
            .create()

        dialog.setOnShowListener {
            // 키보드가 바로 올라오게
            input.requestFocus()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val entered = input.text?.toString().orEmpty()
                if (UpdatePasswordPolicy.verify(entered)) {
                    dialog.dismiss()
                    onVerified()
                } else {
                    input.error = UpdatePasswordPolicy.WRONG_MESSAGE
                    input.setText("")
                    Toast.makeText(activity, UpdatePasswordPolicy.WRONG_MESSAGE, Toast.LENGTH_SHORT).show()
                }
            }
        }
        dialog.show()
    }
}
