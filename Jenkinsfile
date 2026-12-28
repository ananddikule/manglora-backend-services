pipeline {
    agent any
    options {
        timestamps()
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '20'))
        skipDefaultCheckout(true)
    }
    parameters {
        booleanParam(name: 'INTERNAL_ONLY', defaultValue: true,
            description: 'Use ClusterIP during initial owner setup. Otherwise expose the dev NodePort 30010.')
    }
    environment {
        DEPLOY_ENVIRONMENT = 'dev'
        K8S_NAMESPACE = 'default'
        MANGLORA_COMPONENT = 'api'
        IMAGE_REPOSITORY = 'docker.io/ananddikule/manglora-service'
    }
    stages {
        stage('Checkout') {
            steps {
                checkout scm
                script {
                    def commit = sh(script: 'git rev-parse --short=8 HEAD', returnStdout: true).trim()
                    env.IMAGE = "${env.IMAGE_REPOSITORY}:${env.BUILD_NUMBER}-${commit}"
                }
            }
        }
        stage('Check deployment and tools') {
            steps {
                sh '''
                    set -eu
                    java -version
                    docker --version
                    kubectl version --client
                    curl --version
                    python3 k8s/tests/test_deployment.py
                '''
                withCredentials([file(credentialsId: 'janmeter-kubeconfig', variable: 'KUBECONFIG')]) {
                    sh '''
                        set -eu
                        export KUBE_CONTEXT="$(kubectl config current-context)"
                        bash k8s/deploy.sh check
                    '''
                }
            }
        }
        stage('Test') {
            steps { sh './gradlew --no-daemon clean test' }
            post { always { junit testResults: 'build/test-results/test/*.xml', allowEmptyResults: true } }
        }
        stage('Build and push image') {
            steps {
                withCredentials([usernamePassword(credentialsId: 'dockerhub-credentials',
                        usernameVariable: 'DOCKER_USER', passwordVariable: 'DOCKER_TOKEN')]) {
                    sh '''
                        set -eu
                        set +x
                        umask 077
                        DOCKER_CONFIG="$(mktemp -d)"
                        export DOCKER_CONFIG
                        trap 'rm -rf "$DOCKER_CONFIG"' EXIT
                        printf '%s' "$DOCKER_TOKEN" | docker login --username "$DOCKER_USER" --password-stdin
                        unset DOCKER_USER DOCKER_TOKEN
                        bash k8s/build-image.sh
                        docker push "$IMAGE"
                    '''
                }
            }
        }
        stage('Deploy and verify dev') {
            steps {
                withCredentials([file(credentialsId: 'janmeter-kubeconfig', variable: 'KUBECONFIG')]) {
                    sh '''
                        set -eu
                        export KUBE_CONTEXT="$(kubectl config current-context)"
                        bash k8s/deploy.sh deploy
                    '''
                }
            }
        }
    }
}
