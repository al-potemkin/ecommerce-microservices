FROM python:3.12-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY fix_product_ids.py .
CMD ["python", "-u", "fix_product_ids.py"]