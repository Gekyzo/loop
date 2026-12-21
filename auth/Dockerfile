FROM python:3.13-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY service.py .
COPY database/migrations/*.sql database/migrations/
USER 10001:10001
ENV PYTHONDONTWRITEBYTECODE=1
CMD ["gunicorn","-b","0.0.0.0:8091","-w","2","--log-level","critical","service:app"]
