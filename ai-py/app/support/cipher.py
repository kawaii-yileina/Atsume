import base64
import os

from cryptography.hazmat.primitives.ciphers.aead import AESGCM


class CredentialCipher:
    """与 Java AeadCipher 兼容：Base64(12字节IV + AES-GCM密文)。"""

    def __init__(self, base64_key: str) -> None:
        self._aesgcm = None
        key = (base64_key or "").strip()
        if not key:
            return
        raw = base64.b64decode(key)
        if len(raw) not in (16, 24, 32):
            raise ValueError("AES 密钥必须为 Base64 编码的 16/24/32 字节")
        self._aesgcm = AESGCM(raw)

    @property
    def enabled(self) -> bool:
        return self._aesgcm is not None

    def encrypt(self, plain_text: str) -> str:
        if self._aesgcm is None:
            raise RuntimeError("凭据加密未启用")
        iv = os.urandom(12)
        encrypted = self._aesgcm.encrypt(iv, plain_text.encode("utf-8"), None)
        return base64.b64encode(iv + encrypted).decode("ascii")

    def decrypt(self, encoded: str) -> str:
        if self._aesgcm is None:
            raise RuntimeError("凭据加密未启用")
        raw = base64.b64decode(encoded)
        return self._aesgcm.decrypt(raw[:12], raw[12:], None).decode("utf-8")
