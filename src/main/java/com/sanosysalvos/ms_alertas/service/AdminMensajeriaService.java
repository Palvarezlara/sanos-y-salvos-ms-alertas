package com.sanosysalvos.ms_alertas.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.ActualizarStreamRequest;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.ColaResponse;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.CrearColaRequest;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.CrearStreamRequest;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.CrearSuscripcionRequest;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.StreamResponse;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.SuscripcionResponse;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.TopicResponse;
import com.sanosysalvos.ms_alertas.exception.OperacionInvalidaException;
import com.sanosysalvos.ms_alertas.exception.ResourceNotFoundException;

import lombok.RequiredArgsConstructor;
import software.amazon.awssdk.services.kinesis.KinesisClient;
import software.amazon.awssdk.services.kinesis.model.CreateStreamRequest;
import software.amazon.awssdk.services.kinesis.model.DecreaseStreamRetentionPeriodRequest;
import software.amazon.awssdk.services.kinesis.model.DeleteStreamRequest;
import software.amazon.awssdk.services.kinesis.model.DescribeStreamSummaryRequest;
import software.amazon.awssdk.services.kinesis.model.IncreaseStreamRetentionPeriodRequest;
import software.amazon.awssdk.services.kinesis.model.ListStreamsRequest;
import software.amazon.awssdk.services.kinesis.model.ScalingType;
import software.amazon.awssdk.services.kinesis.model.StreamDescriptionSummary;
import software.amazon.awssdk.services.kinesis.model.UpdateShardCountRequest;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.CreateTopicRequest;
import software.amazon.awssdk.services.sns.model.DeleteTopicRequest;
import software.amazon.awssdk.services.sns.model.ListSubscriptionsByTopicRequest;
import software.amazon.awssdk.services.sns.model.ListTopicsRequest;
import software.amazon.awssdk.services.sns.model.SubscribeRequest;
import software.amazon.awssdk.services.sns.model.UnsubscribeRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.DeleteQueueRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlRequest;
import software.amazon.awssdk.services.sqs.model.ListQueuesRequest;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import software.amazon.awssdk.services.sqs.model.QueueDoesNotExistException;

/**
 * Administración de colas SQS, tópicos SNS y streams Kinesis desde la aplicación,
 * sin pasar por Terraform ni por la consola de AWS. Solo lo usa el controlador de
 * administración (rol ADMINISTRADOR).
 *
 * Los errores de AWS (permisos del laboratorio, recurso inexistente) se dejan subir
 * como excepciones del SDK y el GlobalExceptionHandler los traduce a 4xx/502.
 */
@Service
@RequiredArgsConstructor
public class AdminMensajeriaService {

    private static final Logger log = LoggerFactory.getLogger(AdminMensajeriaService.class);

    // Mismos valores que las colas definidas en Terraform (mensajeria.tf)
    private static final int RECEPCIONES_ANTES_DE_FALLIDOS = 3;
    private static final String VISIBILIDAD_SEGUNDOS = "120";
    private static final int SHARDS_POR_DEFECTO = 1;

    private final SqsClient sqsClient;
    private final SnsClient snsClient;
    private final KinesisClient kinesisClient;

    // ---------------------------------------------------------------- SQS

    public List<ColaResponse> listarColas() {
        return sqsClient.listQueues(ListQueuesRequest.builder().build()).queueUrls().stream()
                .map(this::describirCola)
                .toList();
    }

    public ColaResponse crearCola(CrearColaRequest datos) {
        Map<QueueAttributeName, String> atributos = new HashMap<>();
        atributos.put(QueueAttributeName.VISIBILITY_TIMEOUT, VISIBILIDAD_SEGUNDOS);

        if (datos.conColaFallidos()) {
            String urlFallidos = sqsClient.createQueue(CreateQueueRequest.builder()
                    .queueName(datos.nombre() + "-fallidos").build()).queueUrl();
            String arnFallidos = atributosDe(urlFallidos).get(QueueAttributeName.QUEUE_ARN);
            atributos.put(QueueAttributeName.REDRIVE_POLICY, "{\"deadLetterTargetArn\":\"" + arnFallidos
                    + "\",\"maxReceiveCount\":" + RECEPCIONES_ANTES_DE_FALLIDOS + "}");
        }

        String url = sqsClient.createQueue(CreateQueueRequest.builder()
                .queueName(datos.nombre()).attributes(atributos).build()).queueUrl();
        log.info("Administrador creó la cola {}", datos.nombre());
        return describirCola(url);
    }

    public void borrarCola(String nombre, String confirmar) {
        exigirConfirmacion(nombre, confirmar);
        String url = urlDeCola(nombre);
        sqsClient.deleteQueue(DeleteQueueRequest.builder().queueUrl(url).build());
        log.warn("Administrador borró la cola {}", nombre);
    }

    private String urlDeCola(String nombre) {
        try {
            return sqsClient.getQueueUrl(GetQueueUrlRequest.builder().queueName(nombre).build()).queueUrl();
        } catch (QueueDoesNotExistException e) {
            throw new ResourceNotFoundException("Cola no encontrada: " + nombre);
        }
    }

    private Map<QueueAttributeName, String> atributosDe(String url) {
        return sqsClient.getQueueAttributes(GetQueueAttributesRequest.builder()
                .queueUrl(url).attributeNames(QueueAttributeName.ALL).build()).attributes();
    }

    private ColaResponse describirCola(String url) {
        Map<QueueAttributeName, String> a = atributosDe(url);
        return new ColaResponse(
                url.substring(url.lastIndexOf('/') + 1),
                url,
                entero(a.get(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES)),
                entero(a.get(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE)),
                a.get(QueueAttributeName.REDRIVE_POLICY));
    }

    // ---------------------------------------------------------------- SNS

    public List<TopicResponse> listarTopics() {
        return snsClient.listTopicsPaginator(ListTopicsRequest.builder().build()).topics().stream()
                .map(t -> new TopicResponse(nombreDeArn(t.topicArn()), t.topicArn()))
                .toList();
    }

    public TopicResponse crearTopic(String nombre) {
        // createTopic es idempotente: si ya existe, devuelve el mismo ARN
        String arn = snsClient.createTopic(CreateTopicRequest.builder().name(nombre).build()).topicArn();
        log.info("Administrador creó el tópico {}", nombre);
        return new TopicResponse(nombre, arn);
    }

    public void borrarTopic(String nombre, String confirmar) {
        exigirConfirmacion(nombre, confirmar);
        snsClient.deleteTopic(DeleteTopicRequest.builder().topicArn(arnDeTopic(nombre)).build());
        log.warn("Administrador borró el tópico {}", nombre);
    }

    public List<SuscripcionResponse> listarSuscripciones(String topic) {
        return snsClient.listSubscriptionsByTopicPaginator(ListSubscriptionsByTopicRequest.builder()
                .topicArn(arnDeTopic(topic)).build()).subscriptions().stream()
                .map(s -> new SuscripcionResponse(s.subscriptionArn(), s.protocol(), s.endpoint()))
                .toList();
    }

    public SuscripcionResponse suscribir(String topic, CrearSuscripcionRequest datos) {
        String arn = snsClient.subscribe(SubscribeRequest.builder()
                .topicArn(arnDeTopic(topic)).protocol(datos.protocolo()).endpoint(datos.endpoint())
                .returnSubscriptionArn(true).build()).subscriptionArn();
        log.info("Administrador suscribió un destino {} al tópico {}", datos.protocolo(), topic);
        return new SuscripcionResponse(arn, datos.protocolo(), datos.endpoint());
    }

    public void desuscribir(String arnSuscripcion) {
        snsClient.unsubscribe(UnsubscribeRequest.builder().subscriptionArn(arnSuscripcion).build());
        log.warn("Administrador borró la suscripción {}", arnSuscripcion);
    }

    private String arnDeTopic(String nombre) {
        return snsClient.listTopicsPaginator(ListTopicsRequest.builder().build()).topics().stream()
                .map(t -> t.topicArn())
                .filter(arn -> nombre.equals(nombreDeArn(arn)))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Tópico no encontrado: " + nombre));
    }

    // ------------------------------------------------------------ Kinesis

    public List<StreamResponse> listarStreams() {
        return kinesisClient.listStreams(ListStreamsRequest.builder().build()).streamNames().stream()
                .map(this::describirStream)
                .toList();
    }

    public StreamResponse crearStream(CrearStreamRequest datos) {
        int shards = datos.shards() != null ? datos.shards() : SHARDS_POR_DEFECTO;
        kinesisClient.createStream(CreateStreamRequest.builder()
                .streamName(datos.nombre()).shardCount(shards).build());
        log.info("Administrador creó el stream {} con {} shard(s)", datos.nombre(), shards);
        // el stream tarda en quedar ACTIVE: se informa lo pedido y el estado real que vea AWS
        return describirStream(datos.nombre());
    }

    public StreamResponse actualizarStream(String nombre, ActualizarStreamRequest datos) {
        if (datos.shards() == null && datos.retencionHoras() == null) {
            throw new OperacionInvalidaException("Indica shards, retencionHoras o ambos");
        }
        StreamDescriptionSummary actual = resumenDeStream(nombre);

        if (datos.shards() != null && datos.shards() != actual.openShardCount()) {
            kinesisClient.updateShardCount(UpdateShardCountRequest.builder()
                    .streamName(nombre).targetShardCount(datos.shards())
                    .scalingType(ScalingType.UNIFORM_SCALING).build());
        }
        if (datos.retencionHoras() != null && datos.retencionHoras() != actual.retentionPeriodHours()) {
            if (datos.retencionHoras() > actual.retentionPeriodHours()) {
                kinesisClient.increaseStreamRetentionPeriod(IncreaseStreamRetentionPeriodRequest.builder()
                        .streamName(nombre).retentionPeriodHours(datos.retencionHoras()).build());
            } else {
                kinesisClient.decreaseStreamRetentionPeriod(DecreaseStreamRetentionPeriodRequest.builder()
                        .streamName(nombre).retentionPeriodHours(datos.retencionHoras()).build());
            }
        }
        log.info("Administrador modificó el stream {}", nombre);
        return describirStream(nombre);
    }

    public void borrarStream(String nombre, String confirmar) {
        exigirConfirmacion(nombre, confirmar);
        resumenDeStream(nombre); // 404 claro si no existe
        kinesisClient.deleteStream(DeleteStreamRequest.builder().streamName(nombre).build());
        log.warn("Administrador borró el stream {}", nombre);
    }

    private StreamDescriptionSummary resumenDeStream(String nombre) {
        try {
            return kinesisClient.describeStreamSummary(DescribeStreamSummaryRequest.builder()
                    .streamName(nombre).build()).streamDescriptionSummary();
        } catch (software.amazon.awssdk.services.kinesis.model.ResourceNotFoundException e) {
            throw new ResourceNotFoundException("Stream no encontrado: " + nombre);
        }
    }

    private StreamResponse describirStream(String nombre) {
        StreamDescriptionSummary r = resumenDeStream(nombre);
        return new StreamResponse(nombre, r.streamStatusAsString(), r.openShardCount(), r.retentionPeriodHours());
    }

    // ------------------------------------------------------------- común

    /** Para borrar hay que repetir el nombre: evita eliminar un recurso del sistema por un clic o una llamada errónea. */
    private void exigirConfirmacion(String nombre, String confirmar) {
        if (!nombre.equals(confirmar)) {
            throw new OperacionInvalidaException("Para borrar, 'confirmar' debe ser igual al nombre del recurso");
        }
    }

    private String nombreDeArn(String arn) {
        return arn.substring(arn.lastIndexOf(':') + 1);
    }

    private int entero(String valor) {
        return valor == null ? 0 : Integer.parseInt(valor);
    }
}
