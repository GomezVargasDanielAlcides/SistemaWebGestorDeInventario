import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { API_URL } from '../api-url';

export interface UsuarioAutenticado {
  id: number;
  nombre: string;
  apellido: string;
  correo: string;
  debeCambiarContrasena: boolean;
  rol: string;
}

export interface LoginResponse {
  mensaje: string;
  usuario: UsuarioAutenticado;
  token: string;
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly apiUrl = `${API_URL}/auth`;

  iniciarSesion(correo: string, contrasena: string): Observable<LoginResponse> {
    return this.http.post<LoginResponse>(`${this.apiUrl}/login`, { correo, contrasena });
  }

  solicitarRecuperacion(correo: string): Observable<{ mensaje: string }> {
    return this.http.post<{ mensaje: string }>(`${this.apiUrl}/forgot-password`, { email: correo });
  }

  restablecerContrasena(token: string, nueva: string): Observable<{ mensaje: string }> {
    return this.http.post<{ mensaje: string }>(`${this.apiUrl}/reset-password`, { token, newPassword: nueva });
  }

  cerrarSesion(): void {
    sessionStorage.removeItem('emsStoreUser');
    sessionStorage.removeItem('emsStoreToken');
  }

  estaAutenticado(): boolean {
    return sessionStorage.getItem('emsStoreUser') !== null;
  }
}
