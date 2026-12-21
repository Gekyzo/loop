FROM python:3.13-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt && mkdir /images && chown 10001:10001 /images
COPY instagram.py auth_client.py server.py storage.py images.py validation.py import_loop.py ./
COPY database database
COPY web web
ARG RELEASE=dev
RUN sed -i "s/loop-v8/loop-${RELEASE}/" web/sw.js
USER 10001:10001
ENV PYTHONDONTWRITEBYTECODE=1 LOOP_DATA=/images
EXPOSE 8086
CMD ["gunicorn","-b","0.0.0.0:8086","-w","2","--timeout","60","--limit-request-fields","40","--log-level","critical","server:app"]
