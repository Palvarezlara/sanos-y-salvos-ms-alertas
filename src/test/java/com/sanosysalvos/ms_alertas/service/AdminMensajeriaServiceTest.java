package com.sanosysalvos.ms_alertas.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.ActualizarStreamRequest;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.ColaResponse;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.CrearColaRequest;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.CrearStreamRequest;
import com.sanosysalvos.ms_alertas.dto.AdminMensajeriaDto.TopicResponse;
import com.sanosysalvos.ms_alertas.exception.OperacionInvalidaException;
import com.sanosysalvos.ms_alertas.exception.ResourceNotFoundException;

import software.amazon.awssdk.core.pagination.sync.SdkIterable;
import software.amazon.awssdk.services.kinesis.KinesisClient;
import software.amazon.awssdk.services.kinesis.model.CreateStreamRequest;
import software.amazon.awssdk.services.kinesis.model.DecreaseStreamRetentionPeriodRequest;
import software.amazon.awssdk.services.kinesis.model.DeleteStreamRequest;
import software.amazon.awssdk.services.kinesis.model.DescribeStreamSummaryRequest;
import software.amazon.awssdk.services.kinesis.model.DescribeStreamSummaryResponse;
import software.amazon.awssdk.services.kinesis.model.IncreaseStreamRetentionPeriodRequest;
import software.amazon.awssdk.services.kinesis.model.ScalingType;
import software.amazon.awssdk.services.kinesis.model.StreamDescriptionSummary;
import software.amazon.awssdk.services.kinesis.model.UpdateShardCountRequest;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.DeleteTopicRequest;
import software.amazon.awssdk.services.sns.model.ListTopicsRequest;
import software.amazon.awssdk.services.sns.model.Topic;
import software.amazon.awssdk.services.sns.paginators.ListTopicsIterable;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.CreateQueueResponse;
import software.amazon.awssdk.services.sqs.model.DeleteQueueRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesResponse;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlRequest;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import software.amazon.awssdk.services.sqs.model.QueueDoesNotExistException;

@ExtendWith(MockitoExtension.class)
class AdminMensajeriaServiceTest {

    @Mock
    private SqsClient sqsClient;

    @Mock
    private SnsClient snsClient;

    @Mock
    private KinesisClient kinesisClient;

    private AdminMensajeriaService servicio() {
        return new AdminMensajeriaService(sqsClient, snsClient, kinesisClient);
    }

    private static final String URL_BASE = "http://sqs.test/000000000000/";

    // ---------------------------------------------------------------- SQS

    @Test
    void crearCola_conColaDeFallidosLaEnlazaConRedriveDeTresRecepciones() {
        when(sqsClient.createQueue(any(CreateQueueRequest.class))).thenAnswer(inv -> {
            CreateQueueRequest pedido = inv.getArgument(0);
            return CreateQueueResponse.builder().queueUrl(URL_BASE + pedido.queueName()).build();
        });
        when(sqsClient.getQueueAttributes(any(GetQueueAttributesRequest.class))).thenReturn(
                GetQueueAttributesResponse.builder()
                        .attributes(Map.of(QueueAttributeName.QUEUE_ARN, "arn:aws:sqs:us-east-1:0:cola-x-fallidos"))
                        .build());

        ColaResponse cola = servicio().crearCola(new CrearColaRequest("cola-x", true));

        ArgumentCaptor<CreateQueueRequest> captor = ArgumentCaptor.forClass(CreateQueueRequest.class);
        verify(sqsClient, times(2)).createQueue(captor.capture());
        assertThat(captor.getAllValues().get(0).queueName()).isEqualTo("cola-x-fallidos");
        CreateQueueRequest principal = captor.getAllValues().get(1);
        assertThat(principal.queueName()).isEqualTo("cola-x");
        assertThat(principal.attributes().get(QueueAttributeName.REDRIVE_POLICY))
                .contains("arn:aws:sqs:us-east-1:0:cola-x-fallidos")
                .contains("\"maxReceiveCount\":3");
        assertThat(cola.nombre()).isEqualTo("cola-x");
    }

    @Test
    void crearCola_sinColaDeFallidosCreaSoloLaPrincipal() {
        when(sqsClient.createQueue(any(CreateQueueRequest.class)))
                .thenReturn(CreateQueueResponse.builder().queueUrl(URL_BASE + "cola-y").build());
        when(sqsClient.getQueueAttributes(any(GetQueueAttributesRequest.class)))
                .thenReturn(GetQueueAttributesResponse.builder().attributes(Map.of()).build());

        servicio().crearCola(new CrearColaRequest("cola-y", false));

        verify(sqsClient, times(1)).createQueue(any(CreateQueueRequest.class));
    }

    @Test
    void borrarCola_sinConfirmarNoBorraNada() {
        assertThatThrownBy(() -> servicio().borrarCola("cola-contacto", "otra-cosa"))
                .isInstanceOf(OperacionInvalidaException.class);

        verify(sqsClient, never()).deleteQueue(any(DeleteQueueRequest.class));
    }

    @Test
    void borrarCola_confirmadaLaBorra() {
        when(sqsClient.getQueueUrl(any(GetQueueUrlRequest.class)))
                .thenReturn(software.amazon.awssdk.services.sqs.model.GetQueueUrlResponse.builder()
                        .queueUrl(URL_BASE + "cola-x").build());

        servicio().borrarCola("cola-x", "cola-x");

        ArgumentCaptor<DeleteQueueRequest> captor = ArgumentCaptor.forClass(DeleteQueueRequest.class);
        verify(sqsClient).deleteQueue(captor.capture());
        assertThat(captor.getValue().queueUrl()).isEqualTo(URL_BASE + "cola-x");
    }

    @Test
    void borrarCola_inexistenteDevuelveNoEncontrado() {
        when(sqsClient.getQueueUrl(any(GetQueueUrlRequest.class)))
                .thenThrow(QueueDoesNotExistException.builder().message("no existe").build());

        assertThatThrownBy(() -> servicio().borrarCola("fantasma", "fantasma"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(sqsClient, never()).deleteQueue(any(DeleteQueueRequest.class));
    }

    // ---------------------------------------------------------------- SNS

    private void topicsExistentes(String... arns) {
        ListTopicsIterable paginas = org.mockito.Mockito.mock(ListTopicsIterable.class);
        List<Topic> topics = java.util.Arrays.stream(arns).map(a -> Topic.builder().topicArn(a).build()).toList();
        SdkIterable<Topic> iterable = topics::iterator;
        when(paginas.topics()).thenReturn(iterable);
        when(snsClient.listTopicsPaginator(any(ListTopicsRequest.class))).thenReturn(paginas);
    }

    @Test
    void listarTopics_devuelveNombreYArn() {
        topicsExistentes("arn:aws:sns:us-east-1:0:sanos-eventos");

        List<TopicResponse> topics = servicio().listarTopics();

        assertThat(topics).containsExactly(new TopicResponse("sanos-eventos", "arn:aws:sns:us-east-1:0:sanos-eventos"));
    }

    @Test
    void borrarTopic_buscaElArnPorNombreYLoBorra() {
        topicsExistentes("arn:aws:sns:us-east-1:0:otro", "arn:aws:sns:us-east-1:0:sanos-eventos");

        servicio().borrarTopic("sanos-eventos", "sanos-eventos");

        ArgumentCaptor<DeleteTopicRequest> captor = ArgumentCaptor.forClass(DeleteTopicRequest.class);
        verify(snsClient).deleteTopic(captor.capture());
        assertThat(captor.getValue().topicArn()).isEqualTo("arn:aws:sns:us-east-1:0:sanos-eventos");
    }

    @Test
    void borrarTopic_inexistenteDevuelveNoEncontrado() {
        topicsExistentes("arn:aws:sns:us-east-1:0:otro");

        assertThatThrownBy(() -> servicio().borrarTopic("fantasma", "fantasma"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(snsClient, never()).deleteTopic(any(DeleteTopicRequest.class));
    }

    @Test
    void borrarTopic_sinConfirmarNoBorraNada() {
        assertThatThrownBy(() -> servicio().borrarTopic("sanos-eventos", ""))
                .isInstanceOf(OperacionInvalidaException.class);
        verify(snsClient, never()).deleteTopic(any(DeleteTopicRequest.class));
    }

    // ------------------------------------------------------------ Kinesis

    private void streamExistente(int shards, int retencionHoras) {
        when(kinesisClient.describeStreamSummary(any(DescribeStreamSummaryRequest.class)))
                .thenReturn(DescribeStreamSummaryResponse.builder().streamDescriptionSummary(
                        StreamDescriptionSummary.builder().openShardCount(shards)
                                .retentionPeriodHours(retencionHoras).streamStatus("ACTIVE").build()).build());
    }

    @Test
    void crearStream_sinShardsUsaUno() {
        streamExistente(1, 24);

        servicio().crearStream(new CrearStreamRequest("avistamientos-x", null));

        ArgumentCaptor<CreateStreamRequest> captor = ArgumentCaptor.forClass(CreateStreamRequest.class);
        verify(kinesisClient).createStream(captor.capture());
        assertThat(captor.getValue().streamName()).isEqualTo("avistamientos-x");
        assertThat(captor.getValue().shardCount()).isEqualTo(1);
    }

    @Test
    void actualizarStream_sinNingunCampoDevuelveError() {
        assertThatThrownBy(() -> servicio().actualizarStream("s", new ActualizarStreamRequest(null, null)))
                .isInstanceOf(OperacionInvalidaException.class);
    }

    @Test
    void actualizarStream_cambiaShardsYAmpliaLaRetencion() {
        streamExistente(1, 24);

        servicio().actualizarStream("s", new ActualizarStreamRequest(2, 48));

        ArgumentCaptor<UpdateShardCountRequest> shards = ArgumentCaptor.forClass(UpdateShardCountRequest.class);
        verify(kinesisClient).updateShardCount(shards.capture());
        assertThat(shards.getValue().targetShardCount()).isEqualTo(2);
        assertThat(shards.getValue().scalingType()).isEqualTo(ScalingType.UNIFORM_SCALING);
        ArgumentCaptor<IncreaseStreamRetentionPeriodRequest> retencion =
                ArgumentCaptor.forClass(IncreaseStreamRetentionPeriodRequest.class);
        verify(kinesisClient).increaseStreamRetentionPeriod(retencion.capture());
        assertThat(retencion.getValue().retentionPeriodHours()).isEqualTo(48);
    }

    @Test
    void actualizarStream_reduceLaRetencionCuandoElValorEsMenor() {
        streamExistente(1, 72);

        servicio().actualizarStream("s", new ActualizarStreamRequest(null, 24));

        verify(kinesisClient).decreaseStreamRetentionPeriod(any(DecreaseStreamRetentionPeriodRequest.class));
        verify(kinesisClient, never()).updateShardCount(any(UpdateShardCountRequest.class));
    }

    @Test
    void actualizarStream_sinCambiosRealesNoLlamaAAws() {
        streamExistente(1, 24);

        servicio().actualizarStream("s", new ActualizarStreamRequest(1, 24));

        verify(kinesisClient, never()).updateShardCount(any(UpdateShardCountRequest.class));
        verify(kinesisClient, never()).increaseStreamRetentionPeriod(any(IncreaseStreamRetentionPeriodRequest.class));
        verify(kinesisClient, never()).decreaseStreamRetentionPeriod(any(DecreaseStreamRetentionPeriodRequest.class));
    }

    @Test
    void borrarStream_sinConfirmarNoBorraNada() {
        assertThatThrownBy(() -> servicio().borrarStream("s", "x")).isInstanceOf(OperacionInvalidaException.class);
        verify(kinesisClient, never()).deleteStream(any(DeleteStreamRequest.class));
    }

    @Test
    void borrarStream_confirmadoLoBorra() {
        streamExistente(1, 24);

        servicio().borrarStream("s", "s");

        ArgumentCaptor<DeleteStreamRequest> captor = ArgumentCaptor.forClass(DeleteStreamRequest.class);
        verify(kinesisClient).deleteStream(captor.capture());
        assertThat(captor.getValue().streamName()).isEqualTo("s");
    }

    @Test
    void borrarStream_inexistenteDevuelveNoEncontrado() {
        when(kinesisClient.describeStreamSummary(any(DescribeStreamSummaryRequest.class)))
                .thenThrow(software.amazon.awssdk.services.kinesis.model.ResourceNotFoundException.builder()
                        .message("no existe").build());

        assertThatThrownBy(() -> servicio().borrarStream("fantasma", "fantasma"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(kinesisClient, never()).deleteStream(any(DeleteStreamRequest.class));
    }
}
