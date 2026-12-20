"""Скачать и проверить только инструменты сборки. APK пользователь добавляет сам."""
from http.client import HTTPException
from pathlib import Path
from tempfile import NamedTemporaryFile
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, build_opener

from build import CLI, INPUTS, MPP, ROOT, digest


FILES = {
    CLI: 'https://github.com/MorpheApp/morphe-desktop/releases/download/v2.8.0/morphe-desktop-2.8.0-all.jar',
    MPP: 'https://github.com/icysymmetra/tiktok-patches-for-morphe/releases/download/v0.11.0/patches-0.11.0.mpp',
    Path('input/sources.zip'): 'https://codeload.github.com/icysymmetra/tiktok-patches-for-morphe/zip/refs/tags/v0.11.0',
}
MAX_BYTES = 100 * 1024 * 1024


class HTTPSOnly(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if urlsplit(newurl).scheme != 'https':
            raise RuntimeError('Перенаправление без HTTPS запрещено.')
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def fetch(opener, path: Path, url: str) -> None:
    target = ROOT / path
    expected = INPUTS[path]
    if target.is_file() and digest(target) == expected:
        print(f'{path} уже проверен.')
        return

    if urlsplit(url).scheme != 'https':
        raise RuntimeError('Загрузка без HTTPS запрещена.')
    target.parent.mkdir(parents=True, exist_ok=True)
    print(f'Загружаю {path}…', flush=True)
    temp = None
    try:
        with opener.open(url, timeout=60) as response:
            with NamedTemporaryFile(dir=target.parent, suffix='.part', delete=False) as output:
                temp = Path(output.name)
                while chunk := response.read(1024 * 1024):
                    if output.tell() + len(chunk) > MAX_BYTES:
                        raise RuntimeError('Размер файла превышает 100 МиБ.')
                    output.write(chunk)
        if digest(temp) != expected:
            raise RuntimeError('SHA-256 не совпадает. Загруженный файл отклонён.')
        temp.replace(target)
    finally:
        if temp is not None:
            temp.unlink(missing_ok=True)
    print(f'{path} сохранён и проверен.')


def main() -> None:
    opener = build_opener(HTTPSOnly())
    for path, url in FILES.items():
        try:
            fetch(opener, path, url)
        except (OSError, HTTPException, RuntimeError, ValueError) as error:
            raise SystemExit(f'Не удалось подготовить {path}. {error}') from None
    print('Все три файла проверены. APK не загружался, сборка не запускалась.')


if __name__ == '__main__':
    main()
