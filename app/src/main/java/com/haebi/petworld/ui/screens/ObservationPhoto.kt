package com.haebi.petworld.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.haebi.petworld.data.PetPhotoStore
import com.haebi.petworld.data.photoSampleSize
import com.haebi.petworld.ui.theme.PetSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ObservationPhoto(store: PetPhotoStore, fileName: String, description: String) {
    key(store, fileName) {
        val result by produceState<Result<ImageBitmap>?>(null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val path = requireNotNull(store.fileFor(fileName)).path
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(path, bounds)
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = photoSampleSize(bounds.outWidth, bounds.outHeight)
                    }
                    requireNotNull(BitmapFactory.decodeFile(path, options)).asImageBitmap()
                }
            }
        }
        val image = result?.getOrNull()
        if (image == null) {
            Text(if (result == null) "사진을 불러오는 중입니다." else "사진을 열 수 없습니다. 수정에서 사진을 다시 선택해 주세요.")
        } else {
            var open by remember { mutableStateOf(false) }
            Image(
                bitmap = image,
                contentDescription = description,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(180.dp)
                    .clickable(role = Role.Button, onClickLabel = "사진 크게 보기") { open = true },
            )
            if (open) {
                Dialog(onDismissRequest = { open = false }) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(Modifier.padding(PetSpacing.small)) {
                            Image(image, description, Modifier.weight(1f).fillMaxWidth(), contentScale = ContentScale.Fit)
                            TextButton(onClick = { open = false }, modifier = Modifier.align(Alignment.End)) {
                                Text("닫기")
                            }
                        }
                    }
                }
            }
        }
    }
}
