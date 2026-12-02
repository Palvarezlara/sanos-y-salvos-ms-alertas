#!/usr/bin/env bash
# Se ejecuta solo una vez, cuando LocalStack termina de levantar (ver
# "/etc/localstack/init/ready.d" en el docker-compose). Recrea en el
# emulador local la misma infraestructura que arma Terraform en AWS real
# (terraform/mensajeria.tf): un topic SNS, dos colas SQS con su DLQ, cada
# una suscrita al topic filtrando por el atributo "tipoEvento".
set -euo pipefail

echo "Creando infraestructura de mensajeria en LocalStack..."

TOPIC_ARN=$(awslocal sns create-topic --name sanos-eventos --query TopicArn --output text)
echo "Topic: $TOPIC_ARN"

crear_cola() {
  local nombre="$1"
  local tipo_evento="$2"

  local dlq_url dlq_arn url arn

  dlq_url=$(awslocal sqs create-queue --queue-name "${nombre}-fallidos" --query QueueUrl --output text)
  dlq_arn=$(awslocal sqs get-queue-attributes --queue-url "$dlq_url" --attribute-names QueueArn --query Attributes.QueueArn --output text)

  cat > /tmp/redrive.json <<EOF
{"RedrivePolicy": "{\"deadLetterTargetArn\":\"$dlq_arn\",\"maxReceiveCount\":\"3\"}"}
EOF
  url=$(awslocal sqs create-queue --queue-name "$nombre" --attributes file:///tmp/redrive.json --query QueueUrl --output text)
  arn=$(awslocal sqs get-queue-attributes --queue-url "$url" --attribute-names QueueArn --query Attributes.QueueArn --output text)

  cat > /tmp/sub.json <<EOF
{"RawMessageDelivery": "true", "FilterPolicy": "{\"tipoEvento\":[\"$tipo_evento\"]}"}
EOF
  awslocal sns subscribe --topic-arn "$TOPIC_ARN" --protocol sqs --notification-endpoint "$arn" --attributes file:///tmp/sub.json

  echo "Cola: $nombre -> $url (filtra tipoEvento=$tipo_evento)"
}

crear_cola "cola-contacto" "contacto.solicitado"
crear_cola "cola-mascota-reportada" "mascota.reportada"
crear_cola "cola-mascota-reunificada" "mascota.reunificada"
# aviso por correo de mensajes nuevos del chat (lo publica ms-chat, lo envia ms-alertas)
crear_cola "cola-chat-aviso" "chat.mensaje.nuevo"
# reportes eliminados en ms-mascotas: sus alertas de zona dejan de mostrarse
crear_cola "cola-mascota-eliminada" "mascota.eliminada"
# la misma baja la consume ms-chat para borrar las conversaciones del reporte (cada servicio su cola)
crear_cola "cola-chat-mascota-eliminada" "mascota.eliminada"
# reportes rechazados o devueltos a moderacion: su alerta de zona sale del mapa (no es un cierre definitivo)
crear_cola "cola-mascota-retirada" "mascota.retirada"

echo "LocalStack listo."
