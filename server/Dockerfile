FROM python:3.13-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 PIP_DISABLE_PIP_VERSION_CHECK=1 HOOKMILL_DATA=/data
WORKDIR /src
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg && rm -rf /var/lib/apt/lists/*
COPY pyproject.toml README.md LICENSE ./
COPY hookmill_server ./hookmill_server
COPY tests ./tests
RUN pip install --no-cache-dir '.[test]' && useradd --uid 1000 --create-home hookmill && mkdir -p /data && chown hookmill /data
USER hookmill
EXPOSE 8930
HEALTHCHECK --interval=30s --timeout=5s --start-period=15s CMD python -c "import os,urllib.request;urllib.request.urlopen('http://127.0.0.1:%s/api/v1/health'%os.environ.get('HOOKMILL_PORT','8930'))"
CMD ["hookmill","serve"]
